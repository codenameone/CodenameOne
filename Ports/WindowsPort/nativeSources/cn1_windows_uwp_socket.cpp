/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

/*
 * Client sockets for the UWP (Xbox Developer Mode) build, over WinRT's
 * StreamSocket. The desktop build uses WinSock plus Schannel
 * (cn1_windows_socket.c), but SSPI is outside the app partition, and a WinRT
 * socket cannot adopt a WinSock one, so the whole client socket is WinRT here:
 * UpgradeToSslAsync is the STARTTLS. The natives match the desktop file's, so
 * WindowsSocket and everything over it run unchanged.
 */
#if defined(_WIN32) && defined(CN1_WINDOWS_UWP)

#include <winsock2.h>
#include "cn1_windows.h"
#include <roapi.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wrl.h>
#include <wrl/event.h>
#include <wrl/wrappers/corewrappers.h>
#include <windows.foundation.h>
#include <windows.networking.h>
#include <windows.networking.sockets.h>
#include <windows.storage.streams.h>
#include <robuffer.h>

using namespace ABI::Windows::Foundation;
using namespace ABI::Windows::Networking;
using namespace ABI::Windows::Networking::Sockets;
using namespace ABI::Windows::Storage::Streams;
using namespace Microsoft::WRL;
using namespace Microsoft::WRL::Wrappers;

/* The "memory" clobber is what keeps the barrier after the blocking call it follows: without it
 * the compiler may move even a volatile asm above a call (CN1_KEEP_ALIVE in cn1_globals.h). */
#define CN1_SOCKET_KEEP_ALIVE(obj) __asm__ __volatile__("" : : "r"(obj) : "memory")
#define CN1_UWP_READ_CHUNK 65536

typedef struct CN1UwpSocket {
    IStreamSocket* sock;
    IInputStream* in;
    IOutputStream* out;
    IBufferFactory* buffers;
    /* A read that outlived its timeout stays pending and the next read
     * collects it, so no received bytes are dropped. */
    IAsyncOperationWithProgress<IBuffer*, UINT32>* pendingRead;
    HANDLE readDone;
    /* Bytes of the last chunk the caller had no room for. */
    unsigned char* left;
    int leftPos, leftLen;
    int readTimeout;
    int errorCode;
    volatile LONG closed;
    char error[256];
} CN1UwpSocket;

static void cn1UwpInit() {
    RoInitialize(RO_INIT_MULTITHREADED);
}

static BYTE* cn1UwpBufferBytes(IBuffer* b) {
    ComPtr<::Windows::Storage::Streams::IBufferByteAccess> access;
    BYTE* bytes = NULL;
    if (FAILED(b->QueryInterface(IID_PPV_ARGS(&access))) || FAILED(access->Buffer(&bytes))) {
        return NULL;
    }
    return bytes;
}

/* Waits for an IAsyncAction; HRESULT_FROM_WIN32(ERROR_TIMEOUT) when it did not
 * finish within timeoutMillis (it is cancelled then). */
static HRESULT cn1UwpAwaitAction(IAsyncAction* op, DWORD timeoutMillis) {
    Event done(CreateEventExW(nullptr, nullptr, 0, EVENT_ALL_ACCESS));
    if (!done.IsValid()) {
        return E_FAIL;
    }
    HANDLE h = done.Get();
    HRESULT hr = op->put_Completed(Callback<IAsyncActionCompletedHandler>(
            [h](IAsyncAction*, AsyncStatus) {
                SetEvent(h);
                return S_OK;
            }).Get());
    if (FAILED(hr)) {
        return hr;
    }
    /* No park here: every caller already holds this thread parked, and the
     * yield/resume macros do not nest (an inner resume would reactivate it). */
    DWORD cn1AwaitWait = WaitForSingleObject(h, timeoutMillis); // cn1-blocking: wrapper; callers are checked
    if (cn1AwaitWait != WAIT_OBJECT_0) {
        ComPtr<IAsyncInfo> info;
        if (SUCCEEDED(op->QueryInterface(IID_PPV_ARGS(&info)))) {
            info->Cancel();
        }
        /* No park here: every caller already holds this thread parked, and the
         * yield/resume macros do not nest (an inner resume would reactivate it). */
        WaitForSingleObject(h, 5000); // cn1-blocking: wrapper; callers are checked
        return HRESULT_FROM_WIN32(ERROR_TIMEOUT);
    }
    ComPtr<IAsyncInfo> info;
    if (SUCCEEDED(op->QueryInterface(IID_PPV_ARGS(&info)))) {
        HRESULT code = S_OK;
        info->get_ErrorCode(&code);
        if (FAILED(code)) {
            return code;
        }
    }
    return op->GetResults();
}

static const char* cn1UwpTlsText(HRESULT hr) {
    switch ((unsigned long) hr) {
        case 0x800B0109UL: return "the certificate chain is not trusted";
        case 0x800B0101UL: return "the certificate has expired";
        case 0x800B010FUL: return "the certificate does not match the host name";
        case 0x80092012UL: return "the certificate's revocation could not be checked";
        case 0x800B010CUL: return "the certificate was revoked";
        default: return NULL;
    }
}

static void cn1UwpSetError(CN1UwpSocket* s, const char* what, HRESULT hr) {
    const char* text = cn1UwpTlsText(hr);
    s->errorCode = (int) hr;
    if (hr == HRESULT_FROM_WIN32(ERROR_TIMEOUT)) {
        snprintf(s->error, sizeof(s->error), "%s: timed out", what);
    } else if (text) {
        snprintf(s->error, sizeof(s->error), "%s: %s", what, text);
    } else {
        snprintf(s->error, sizeof(s->error), "%s (0x%08lx)", what, (unsigned long) hr);
    }
}

static bool cn1UwpHostName(const char* host, IHostName** out) {
    wchar_t wide[512];
    ComPtr<IHostNameFactory> factory;
    HString name;
    if (MultiByteToWideChar(CP_UTF8, 0, host, -1, wide, 512) == 0) {
        return false;
    }
    if (FAILED(RoGetActivationFactory(HStringReference(RuntimeClass_Windows_Networking_HostName).Get(),
            IID_PPV_ARGS(&factory)))) {
        return false;
    }
    name.Set(wide);
    return SUCCEEDED(factory->CreateHostName(name.Get(), out));
}

static void cn1UwpRelease(CN1UwpSocket* s) {
    if (s->pendingRead) {
        s->pendingRead->Release();
    }
    if (s->readDone) {
        CloseHandle(s->readDone);
    }
    if (s->in) {
        s->in->Release();
    }
    if (s->out) {
        s->out->Release();
    }
    if (s->buffers) {
        s->buffers->Release();
    }
    if (s->sock) {
        s->sock->Release();
    }
    free(s->left);
    free(s);
}

extern "C" JAVA_LONG com_codename1_impl_windows_WindowsNative_socketConnect___java_lang_String_int_int_R_long(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT host, JAVA_INT port, JAVA_INT timeoutMillis) {
    const char* h;
    wchar_t service[16];
    ComPtr<IInspectable> instance;
    ComPtr<IHostName> hostName;
    ComPtr<IAsyncAction> op;
    CN1UwpSocket* s;
    HRESULT hr;
    if (host == JAVA_NULL || port < 1 || port > 65535) {
        return 0;
    }
    h = stringToUTF8(threadStateData, host);
    s = (CN1UwpSocket*) calloc(1, sizeof(CN1UwpSocket));
    if (s == NULL) {
        return 0;
    }
    CN1_YIELD_THREAD;
    cn1UwpInit();
    _snwprintf(service, 16, L"%d", (int) port);
    service[15] = 0;
    hr = RoActivateInstance(HStringReference(RuntimeClass_Windows_Networking_Sockets_StreamSocket).Get(), &instance);
    if (SUCCEEDED(hr)) {
        hr = instance.CopyTo(&s->sock);
    }
    if (SUCCEEDED(hr)) {
        hr = RoGetActivationFactory(HStringReference(RuntimeClass_Windows_Storage_Streams_Buffer).Get(),
                IID_PPV_ARGS(&s->buffers));
    }
    if (SUCCEEDED(hr) && !cn1UwpHostName(h, &hostName)) {
        hr = E_INVALIDARG;
    }
    if (SUCCEEDED(hr)) {
        hr = s->sock->ConnectAsync(hostName.Get(), HStringReference(service).Get(), &op);
    }
    if (SUCCEEDED(hr)) {
        hr = cn1UwpAwaitAction(op.Get(), timeoutMillis > 0 ? (DWORD) timeoutMillis : INFINITE);
    }
    if (SUCCEEDED(hr)) {
        hr = s->sock->get_InputStream(&s->in);
    }
    if (SUCCEEDED(hr)) {
        hr = s->sock->get_OutputStream(&s->out);
    }
    if (SUCCEEDED(hr)) {
        s->readDone = CreateEventExW(nullptr, nullptr, 0, EVENT_ALL_ACCESS);
        if (s->readDone == NULL) {
            hr = E_FAIL;
        }
    }
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(host);
    if (FAILED(hr)) {
        cn1UwpRelease(s);
        cn1WindowsLog("socketConnect: StreamSocket connect failed");
        return 0;
    }
    return (JAVA_LONG) (intptr_t) s;
}

extern "C" JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_socketStartTls___long_java_lang_String_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_OBJECT host) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    ComPtr<IHostName> hostName;
    ComPtr<IAsyncAction> op;
    const char* h;
    HRESULT hr;
    if (s == NULL || s->closed) {
        return JAVA_FALSE;
    }
    if (host == JAVA_NULL) {
        snprintf(s->error, sizeof(s->error), "TLS needs a host name");
        return JAVA_FALSE;
    }
    h = stringToUTF8(threadStateData, host);
    CN1_YIELD_THREAD;
    cn1UwpInit();
    hr = cn1UwpHostName(h, &hostName) ? S_OK : E_INVALIDARG;
    if (SUCCEEDED(hr)) {
        /* Tls12 is the floor; Windows negotiates 1.3 where both ends can. The
         * chain and the host name are validated against hostName. */
        hr = s->sock->UpgradeToSslAsync(SocketProtectionLevel_Tls12, hostName.Get(), &op);
    }
    if (SUCCEEDED(hr)) {
        hr = cn1UwpAwaitAction(op.Get(), s->readTimeout > 0 ? (DWORD) s->readTimeout : 30000);
    }
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(host);
    if (FAILED(hr)) {
        cn1UwpSetError(s, "TLS handshake failed", hr);
        return JAVA_FALSE;
    }
    return JAVA_TRUE;
}

/* Starts (or keeps) a read and waits for it; 1 data in left, 0 timed out, -1
 * end of stream or failure. */
static int cn1UwpFill(CN1UwpSocket* s) {
    HRESULT hr = S_OK;
    if (s->pendingRead == NULL) {
        ComPtr<IBuffer> buffer;
        HANDLE done = s->readDone;
        hr = s->buffers->Create(CN1_UWP_READ_CHUNK, &buffer);
        if (SUCCEEDED(hr)) {
            hr = s->in->ReadAsync(buffer.Get(), CN1_UWP_READ_CHUNK, InputStreamOptions_Partial, &s->pendingRead);
        }
        if (SUCCEEDED(hr)) {
            ResetEvent(done);
            hr = s->pendingRead->put_Completed(Callback<IAsyncOperationWithProgressCompletedHandler<IBuffer*, UINT32>>(
                    [done](IAsyncOperationWithProgress<IBuffer*, UINT32>*, AsyncStatus) {
                        SetEvent(done);
                        return S_OK;
                    }).Get());
        }
        if (FAILED(hr)) {
            s->errorCode = (int) hr;
            return -1;
        }
    }
    /* No park here: socketRead already holds this thread parked, and the
     * yield/resume macros do not nest (an inner resume would reactivate it). */
    DWORD cn1ReadWait = WaitForSingleObject(s->readDone, s->readTimeout > 0 ? (DWORD) s->readTimeout : INFINITE); // cn1-blocking: wrapper; callers are checked
    if (cn1ReadWait != WAIT_OBJECT_0) {
        return 0;
    }
    {
        ComPtr<IBuffer> result;
        UINT32 length = 0;
        BYTE* bytes;
        hr = s->pendingRead->GetResults(&result);
        s->pendingRead->Release();
        s->pendingRead = NULL;
        if (FAILED(hr) || !result || FAILED(result->get_Length(&length)) || length == 0) {
            if (FAILED(hr)) {
                cn1UwpSetError(s, "read failed", hr);
            }
            return -1;
        }
        bytes = cn1UwpBufferBytes(result.Get());
        if (bytes == NULL) {
            return -1;
        }
        if (s->left == NULL) {
            s->left = (unsigned char*) malloc(CN1_UWP_READ_CHUNK);
            if (s->left == NULL) {
                return -1;
            }
        }
        memcpy(s->left, bytes, length);
        s->leftPos = 0;
        s->leftLen = (int) length;
        return 1;
    }
}

extern "C" JAVA_INT com_codename1_impl_windows_WindowsNative_socketRead___long_byte_1ARRAY_int_int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    JAVA_ARRAY_BYTE* data;
    int r = 1, n;
    if (s == NULL || s->closed || buffer == JAVA_NULL || length <= 0) {
        return -1;
    }
    data = (JAVA_ARRAY_BYTE*) CN1_ARRAY_DATA(buffer);
    if (s->leftPos >= s->leftLen) {
        CN1_YIELD_THREAD;
        r = cn1UwpFill(s);
        CN1_RESUME_THREAD;
    }
    CN1_SOCKET_KEEP_ALIVE(buffer);
    if (r <= 0) {
        return r == 0 ? 0 : -1;
    }
    n = s->leftLen - s->leftPos;
    if (n > length) {
        n = length;
    }
    memcpy(data + offset, s->left + s->leftPos, n);
    s->leftPos += n;
    return (JAVA_INT) n;
}

extern "C" JAVA_INT com_codename1_impl_windows_WindowsNative_socketWrite___long_byte_1ARRAY_int_int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_OBJECT buffer, JAVA_INT offset, JAVA_INT length) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    ComPtr<IBuffer> out;
    ComPtr<IAsyncOperationWithProgress<UINT32, UINT32>> op;
    HRESULT hr;
    BYTE* bytes;
    if (s == NULL || s->closed || buffer == JAVA_NULL || length <= 0) {
        return 0;
    }
    hr = s->buffers->Create((UINT32) length, &out);
    if (SUCCEEDED(hr)) {
        bytes = cn1UwpBufferBytes(out.Get());
        hr = bytes == NULL ? E_FAIL : out->put_Length((UINT32) length);
        if (SUCCEEDED(hr)) {
            memcpy(bytes, ((JAVA_ARRAY_BYTE*) CN1_ARRAY_DATA(buffer)) + offset, length);
        }
    }
    CN1_SOCKET_KEEP_ALIVE(buffer);
    if (SUCCEEDED(hr)) {
        hr = s->out->WriteAsync(out.Get(), &op);
    }
    if (SUCCEEDED(hr)) {
        Event done(CreateEventExW(nullptr, nullptr, 0, EVENT_ALL_ACCESS));
        HANDLE h = done.Get();
        UINT32 written = 0;
        hr = op->put_Completed(Callback<IAsyncOperationWithProgressCompletedHandler<UINT32, UINT32>>(
                [h](IAsyncOperationWithProgress<UINT32, UINT32>*, AsyncStatus) {
                    SetEvent(h);
                    return S_OK;
                }).Get());
        if (SUCCEEDED(hr)) {
            CN1_YIELD_THREAD;
            WaitForSingleObject(h, INFINITE);
            CN1_RESUME_THREAD;
            hr = op->GetResults(&written);
        }
    }
    if (FAILED(hr)) {
        cn1UwpSetError(s, "write failed", hr);
        return -1;
    }
    return length;
}

extern "C" JAVA_INT com_codename1_impl_windows_WindowsNative_socketAvailable___long_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    return s == NULL ? 0 : (JAVA_INT) (s->leftLen - s->leftPos);
}

extern "C" JAVA_VOID com_codename1_impl_windows_WindowsNative_socketClose___long(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    ComPtr<IClosable> closable;
    if (s == NULL) {
        return;
    }
    InterlockedExchange(&s->closed, 1);
    if (s->pendingRead) {
        ComPtr<IAsyncInfo> info;
        if (SUCCEEDED(s->pendingRead->QueryInterface(IID_PPV_ARGS(&info)))) {
            info->Cancel();
        }
    }
    if (s->sock && SUCCEEDED(s->sock->QueryInterface(IID_PPV_ARGS(&closable)))) {
        closable->Close();
    }
    cn1UwpRelease(s);
}

extern "C" JAVA_INT com_codename1_impl_windows_WindowsNative_socketErrorCode___long_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    return s == NULL ? -1 : (JAVA_INT) s->errorCode;
}

extern "C" JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_socketConnected___long_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    return s != NULL && !s->closed ? JAVA_TRUE : JAVA_FALSE;
}

extern "C" JAVA_VOID com_codename1_impl_windows_WindowsNative_socketSetReadTimeout___long_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket, JAVA_INT millis) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    if (s != NULL) {
        s->readTimeout = millis > 0 ? millis : 0;
    }
}

extern "C" JAVA_OBJECT com_codename1_impl_windows_WindowsNative_socketErrorMessage___long_R_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG socket) {
    CN1UwpSocket* s = (CN1UwpSocket*) (intptr_t) socket;
    if (s == NULL || s->error[0] == 0) {
        return JAVA_NULL;
    }
    return newStringFromCString(threadStateData, s->error);
}

extern "C" JAVA_OBJECT com_codename1_impl_windows_WindowsNative_getHostOrIP___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    static volatile LONG started = 0;
    char name[256];
    if (InterlockedCompareExchange(&started, 1, 0) == 0) {
        WSADATA wsa;
        WSAStartup(MAKEWORD(2, 2), &wsa);
    }
    if (gethostname(name, sizeof(name)) != 0) {
        return JAVA_NULL;
    }
    return newStringFromCString(threadStateData, name);
}

#endif /* _WIN32 && CN1_WINDOWS_UWP */
