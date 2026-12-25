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
 * Raw TCP client sockets for the Windows port, over WinSock2. Backs the
 * com.codename1.io.Socket SPI (and, through it, com.codename1.io.WebSocket).
 * A socket peer is a CN1Socket* carrying the WinSock SOCKET and the last error;
 * reads block (recv) like every other Codename One port, the EDT/worker thread
 * that owns the connection drives them. winsock2.h must precede windows.h, so
 * it is included before cn1_windows.h.
 */

#if defined(_WIN32) && !defined(CN1_WINDOWS_UWP) /* UWP: cn1_windows_uwp_socket.cpp */

#include <winsock2.h>
#include <ws2tcpip.h>
#include "cn1_windows.h"
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#define SECURITY_WIN32
#include <security.h>
#include <schannel.h>
/* Schannel's SSPI entry points; the generated project's link line lists only
 * what the other natives need. */
#pragma comment(lib, "secur32.lib")
#pragma comment(lib, "crypt32.lib")
#ifndef SECURITY_FLAG_IGNORE_CERT_CN_INVALID
/* wininet.h's value, which the SSL chain policy also takes in fdwChecks. */
#define SECURITY_FLAG_IGNORE_CERT_CN_INVALID 0x00001000
#endif

/* Forces a socket read/write buffer object to stay live across a parked blocking
 * call so the conservative GC can't sweep it mid-I/O (see socketRead). An
 * address-escape asm (the frameless GC anchor idiom): unlike a store to a
 * `volatile void*` static -- which qualifies the POINTEE, not the pointer, so the
 * write is an eliminable dead store under whole-program optimization -- this
 * cannot be optimized away and shares no cross-thread state. clang-cl (the
 * compiler for this port) supports GNU inline asm. */
/* The "memory" clobber is what keeps the barrier after the blocking call it follows: without it
 * the compiler may move even a volatile asm above a call (CN1_KEEP_ALIVE in cn1_globals.h). */
#define CN1_SOCKET_KEEP_ALIVE(obj) __asm__ __volatile__("" : : "r"(obj) : "memory")

typedef struct CN1Socket {
    SOCKET s;
    int errorCode;
    /* Read timeout in milliseconds, 0 for none (setSocketReadTimeout). */
    int readTimeout;
    char error[256];
    /* Schannel state once startTls succeeded. Reads and writes each hold their
     * own lock across a whole record, so a reader waiting in recv never blocks
     * a writer; ctxLock covers only the EncryptMessage/DecryptMessage calls on
     * the shared context. */
    int tls;
    CredHandle cred;
    CtxtHandle ctx;
    SecPkgContext_StreamSizes sizes;
    CRITICAL_SECTION readLock, writeLock, ctxLock;
    /* Received ciphertext not yet decrypted, and decrypted bytes not yet
     * returned to the caller (a record can be larger than the read). */
    char* enc;
    int encLen, encCap;
    char* plain;
    int plainPos, plainLen;
} CN1Socket;

#define CN1_TLS_BUFFER 0x10000
#define CN1_TLS_TIMEOUT (-2)

static volatile LONG cn1SockStarted = 0;

static void cn1SockEnsureStartup(void) {
    if (InterlockedCompareExchange(&cn1SockStarted, 1, 0) == 0) {
        WSADATA wsa;
        WSAStartup(MAKEWORD(2, 2), &wsa);
    }
}

/* Waits until the socket is readable; 1 ready, 0 timed out, -1 failed. The
 * caller has already yielded the thread state. */
static int cn1SockWaitReadable(SOCKET s, int timeoutMillis) {
    fd_set readable;
    struct timeval tv;
    int r;
    if (timeoutMillis <= 0) {
        return 1;
    }
    FD_ZERO(&readable);
    FD_SET(s, &readable);
    tv.tv_sec = timeoutMillis / 1000;
    tv.tv_usec = (timeoutMillis % 1000) * 1000;
    r = select(0, &readable, NULL, NULL, &tv);
    return r == SOCKET_ERROR ? -1 : (r > 0 ? 1 : 0);
}

static int cn1SockSendAll(SOCKET s, const char* data, int length) {
    int sent = 0;
    while (sent < length) {
        int n = send(s, data + sent, length - sent, 0);
        if (n == SOCKET_ERROR) {
            return -1;
        }
        sent += n;
    }
    return sent;
}

static const char* cn1TlsStatusText(SECURITY_STATUS st) {
    switch (st) {
        case SEC_E_UNTRUSTED_ROOT: return "the certificate chain is not trusted";
        case SEC_E_CERT_EXPIRED: return "the certificate has expired";
        case SEC_E_WRONG_PRINCIPAL: return "the certificate does not match the host name";
        case SEC_E_CERT_UNKNOWN: return "the certificate is not valid";
        case CERT_E_REVOKED: return "the certificate was revoked";
        case CERT_E_UNTRUSTEDROOT: return "the certificate chain is not trusted";
        case CERT_E_EXPIRED: return "the certificate has expired";
        case CERT_E_CN_NO_MATCH: return "the certificate does not match the host name";
        case CERT_E_CHAINING: return "the certificate chain is incomplete";
        case SEC_E_ALGORITHM_MISMATCH: return "no cipher in common with the server";
        case SEC_E_ILLEGAL_MESSAGE: return "the server sent an invalid TLS message";
        case SEC_E_DECRYPT_FAILURE: return "a TLS record failed to decrypt";
        default: return NULL;
    }
}

static void cn1TlsSetError(CN1Socket* peer, const char* what, SECURITY_STATUS st) {
    const char* text = cn1TlsStatusText(st);
    if (text) {
        snprintf(peer->error, sizeof(peer->error), "%s: %s", what, text);
    } else {
        snprintf(peer->error, sizeof(peer->error), "%s (0x%08lx)", what, (unsigned long) st);
    }
}

/* Receives more ciphertext after what is buffered. 1 got data, 0 timed out,
 * -1 closed or failed. */
static int cn1TlsRecvMore(CN1Socket* peer, int timeoutMillis) {
    int n, ready;
    if (peer->encLen >= peer->encCap) {
        snprintf(peer->error, sizeof(peer->error), "TLS record larger than the buffer");
        return -1;
    }
    ready = cn1SockWaitReadable(peer->s, timeoutMillis);
    if (ready <= 0) {
        return ready;
    }
    n = recv(peer->s, peer->enc + peer->encLen, peer->encCap - peer->encLen, 0);
    if (n == SOCKET_ERROR) {
        peer->errorCode = WSAGetLastError();
        return -1;
    }
    if (n == 0) {
        return -1;
    }
    peer->encLen += n;
    return 1;
}

static void cn1TlsFree(CN1Socket* peer) {
    if (peer->tls) {
        DeleteSecurityContext(&peer->ctx);
        FreeCredentialsHandle(&peer->cred);
        DeleteCriticalSection(&peer->readLock);
        DeleteCriticalSection(&peer->writeLock);
        DeleteCriticalSection(&peer->ctxLock);
        peer->tls = 0;
    }
    free(peer->enc);
    free(peer->plain);
    peer->enc = NULL;
    peer->plain = NULL;
}

/* One TLS read: 1+ bytes, 0 at end of stream, CN1_TLS_TIMEOUT, or -1. */
static int cn1TlsRead(CN1Socket* peer, char* out, int length) {
    for (;;) {
        SecBuffer bufs[4];
        SecBufferDesc desc;
        SECURITY_STATUS st;
        int i, r;
        if (peer->plainPos < peer->plainLen) {
            int n = peer->plainLen - peer->plainPos;
            if (n > length) {
                n = length;
            }
            memcpy(out, peer->plain + peer->plainPos, n);
            peer->plainPos += n;
            return n;
        }
        if (peer->encLen > 0) {
            bufs[0].BufferType = SECBUFFER_DATA;
            bufs[0].pvBuffer = peer->enc;
            bufs[0].cbBuffer = (unsigned long) peer->encLen;
            for (i = 1; i < 4; i++) {
                bufs[i].BufferType = SECBUFFER_EMPTY;
                bufs[i].pvBuffer = NULL;
                bufs[i].cbBuffer = 0;
            }
            desc.ulVersion = SECBUFFER_VERSION;
            desc.cBuffers = 4;
            desc.pBuffers = bufs;
            EnterCriticalSection(&peer->ctxLock); // cn1-blocking: peer->ctxLock guards a short critical section (2 lines) that never waits, enters Java or takes another lock
            st = DecryptMessage(&peer->ctx, &desc, 0, NULL);
            LeaveCriticalSection(&peer->ctxLock);
            if (st == SEC_E_OK) {
                SecBuffer* data = NULL;
                SecBuffer* extra = NULL;
                for (i = 1; i < 4; i++) {
                    if (bufs[i].BufferType == SECBUFFER_DATA) {
                        data = &bufs[i];
                    } else if (bufs[i].BufferType == SECBUFFER_EXTRA) {
                        extra = &bufs[i];
                    }
                }
                /* The plaintext lies inside enc, so copy it out before the
                 * extra bytes are moved over it. */
                peer->plainPos = 0;
                peer->plainLen = 0;
                if (data && data->cbBuffer > 0) {
                    memcpy(peer->plain, data->pvBuffer, data->cbBuffer);
                    peer->plainLen = (int) data->cbBuffer;
                }
                if (extra && extra->cbBuffer > 0) {
                    memmove(peer->enc, peer->enc + peer->encLen - extra->cbBuffer, extra->cbBuffer);
                    peer->encLen = (int) extra->cbBuffer;
                } else {
                    peer->encLen = 0;
                }
                continue;
            }
            if (st == SEC_I_CONTEXT_EXPIRED) {
                return 0; /* close_notify */
            }
            if (st != SEC_E_INCOMPLETE_MESSAGE) {
                cn1TlsSetError(peer, "TLS read failed", st);
                return -1;
            }
        }
        r = cn1TlsRecvMore(peer, peer->readTimeout);
        if (r == 0) {
            return CN1_TLS_TIMEOUT;
        }
        if (r < 0) {
            return peer->encLen == 0 ? 0 : -1;
        }
    }
}

static int cn1TlsWrite(CN1Socket* peer, const char* data, int length) {
    int done = 0;
    int max = (int) peer->sizes.cbMaximumMessage;
    char* rec = (char*) malloc(peer->sizes.cbHeader + max + peer->sizes.cbTrailer);
    if (rec == NULL) {
        return -1;
    }
    while (done < length) {
        SecBuffer bufs[4];
        SecBufferDesc desc;
        SECURITY_STATUS st;
        int n = length - done < max ? length - done : max;
        memcpy(rec + peer->sizes.cbHeader, data + done, n);
        bufs[0].BufferType = SECBUFFER_STREAM_HEADER;
        bufs[0].pvBuffer = rec;
        bufs[0].cbBuffer = peer->sizes.cbHeader;
        bufs[1].BufferType = SECBUFFER_DATA;
        bufs[1].pvBuffer = rec + peer->sizes.cbHeader;
        bufs[1].cbBuffer = (unsigned long) n;
        bufs[2].BufferType = SECBUFFER_STREAM_TRAILER;
        bufs[2].pvBuffer = rec + peer->sizes.cbHeader + n;
        bufs[2].cbBuffer = peer->sizes.cbTrailer;
        bufs[3].BufferType = SECBUFFER_EMPTY;
        bufs[3].pvBuffer = NULL;
        bufs[3].cbBuffer = 0;
        desc.ulVersion = SECBUFFER_VERSION;
        desc.cBuffers = 4;
        desc.pBuffers = bufs;
        EnterCriticalSection(&peer->ctxLock); // cn1-blocking: peer->ctxLock guards a short critical section (2 lines) that never waits, enters Java or takes another lock
        st = EncryptMessage(&peer->ctx, 0, &desc, 0);
        LeaveCriticalSection(&peer->ctxLock);
        if (st != SEC_E_OK) {
            cn1TlsSetError(peer, "TLS write failed", st);
            break;
        }
        if (cn1SockSendAll(peer->s, rec, (int) (bufs[0].cbBuffer + bufs[1].cbBuffer + bufs[2].cbBuffer)) < 0) {
            peer->errorCode = WSAGetLastError();
            break;
        }
        done += n;
    }
    free(rec);
    return done == 0 && length > 0 ? -1 : done;
}

/*
 * Checks the server certificate the way a browser does: the chain must build to
 * a root in the system store, and the SSL policy must accept it for host (name
 * or IP). Done here rather than with SCH_CRED_AUTO_CRED_VALIDATION because that
 * flag's checking is up to the Schannel in use (Wine's, for one, skips it); an
 * explicit chain and policy check behaves the same everywhere.
 */
/* True if the certificate lists this IP address (raw bytes, 4 or 16 long)
 * among its subject alternative names. */
static int cn1TlsCertHasIp(PCCERT_CONTEXT cert, const unsigned char* ip, DWORD ipLen) {
    PCERT_EXTENSION ext = CertFindExtension(szOID_SUBJECT_ALT_NAME2,
            cert->pCertInfo->cExtension, cert->pCertInfo->rgExtension);
    CERT_ALT_NAME_INFO* names = NULL;
    DWORD size = 0, i;
    int found = 0;
    if (ext == NULL || !CryptDecodeObjectEx(X509_ASN_ENCODING, X509_ALTERNATE_NAME,
            ext->Value.pbData, ext->Value.cbData, CRYPT_DECODE_ALLOC_FLAG, NULL, &names, &size)) {
        return 0;
    }
    for (i = 0; i < names->cAltEntry && !found; i++) {
        CERT_ALT_NAME_ENTRY* e = &names->rgAltEntry[i];
        found = e->dwAltNameChoice == CERT_ALT_NAME_IP_ADDRESS && e->IPAddress.cbData == ipLen
                && memcmp(e->IPAddress.pbData, ip, ipLen) == 0;
    }
    LocalFree(names);
    return found;
}

static int cn1TlsVerify(CN1Socket* peer, const wchar_t* host) {
    unsigned char ip[16];
    DWORD ipLen = 0;
    PCCERT_CONTEXT cert = NULL;
    PCCERT_CHAIN_CONTEXT chain = NULL;
    CERT_CHAIN_PARA chainPara;
    SSL_EXTRA_CERT_CHAIN_POLICY_PARA ssl;
    CERT_CHAIN_POLICY_PARA policyPara;
    CERT_CHAIN_POLICY_STATUS status;
    SECURITY_STATUS st;
    int ok = 0;
    st = QueryContextAttributesW(&peer->ctx, SECPKG_ATTR_REMOTE_CERT_CONTEXT, (PVOID) &cert);
    if (st != SEC_E_OK || cert == NULL) {
        cn1TlsSetError(peer, "TLS: the server sent no certificate", st);
        return 0;
    }
    /* An IP literal is matched against the certificate's IP addresses here;
     * the SSL policy compares the server name with DNS names. */
    if (InetPtonW(AF_INET, host, ip) == 1) {
        ipLen = 4;
    } else if (InetPtonW(AF_INET6, host, ip) == 1) {
        ipLen = 16;
    }
    ZeroMemory(&chainPara, sizeof(chainPara));
    chainPara.cbSize = sizeof(chainPara);
    if (!CertGetCertificateChain(NULL, cert, NULL, cert->hCertStore, &chainPara, 0, NULL, &chain)) {
        snprintf(peer->error, sizeof(peer->error), "TLS certificate rejected: the chain could not be built (%lu)",
                (unsigned long) GetLastError());
    } else {
        ZeroMemory(&ssl, sizeof(ssl));
        ssl.cbSize = sizeof(ssl);
        ssl.dwAuthType = AUTHTYPE_SERVER;
        ssl.pwszServerName = (WCHAR*) host;
        if (ipLen != 0) {
            ssl.fdwChecks = SECURITY_FLAG_IGNORE_CERT_CN_INVALID;
        }
        ZeroMemory(&policyPara, sizeof(policyPara));
        policyPara.cbSize = sizeof(policyPara);
        policyPara.pvExtraPolicyPara = &ssl;
        ZeroMemory(&status, sizeof(status));
        status.cbSize = sizeof(status);
        if (!CertVerifyCertificateChainPolicy(CERT_CHAIN_POLICY_SSL, chain, &policyPara, &status)) {
            snprintf(peer->error, sizeof(peer->error), "TLS certificate rejected: the policy check failed (%lu)",
                    (unsigned long) GetLastError());
        } else if (status.dwError != 0) {
            cn1TlsSetError(peer, "TLS certificate rejected", (SECURITY_STATUS) status.dwError);
        } else if (ipLen != 0 && !cn1TlsCertHasIp(cert, ip, ipLen)) {
            cn1TlsSetError(peer, "TLS certificate rejected", (SECURITY_STATUS) CERT_E_CN_NO_MATCH);
        } else {
            ok = 1;
        }
        CertFreeCertificateChain(chain);
    }
    CertFreeCertificateContext(cert);
    return ok;
}

/* The client handshake, then cn1TlsVerify. */
static int cn1TlsHandshake(CN1Socket* peer, const char* host) {
    SCHANNEL_CRED sc;
    SECURITY_STATUS st;
    wchar_t whost[256];
    int first = 1, haveCtx = 0, timeout = peer->readTimeout > 0 ? peer->readTimeout : 30000;
    if (MultiByteToWideChar(CP_UTF8, 0, host, -1, whost, 256) == 0) {
        snprintf(peer->error, sizeof(peer->error), "TLS host name too long");
        return 0;
    }
    ZeroMemory(&sc, sizeof(sc));
    sc.dwVersion = SCHANNEL_CRED_VERSION;
    sc.dwFlags = SCH_CRED_MANUAL_CRED_VALIDATION | SCH_CRED_NO_DEFAULT_CREDS | SCH_USE_STRONG_CRYPTO;
    st = AcquireCredentialsHandleW(NULL, (SEC_WCHAR*) UNISP_NAME_W, SECPKG_CRED_OUTBOUND, NULL, &sc,
            NULL, NULL, &peer->cred, NULL);
    if (st != SEC_E_OK) {
        cn1TlsSetError(peer, "TLS credentials unavailable", st);
        return 0;
    }
    peer->encCap = CN1_TLS_BUFFER;
    peer->enc = (char*) malloc(CN1_TLS_BUFFER);
    peer->plain = (char*) malloc(CN1_TLS_BUFFER);
    peer->encLen = 0;
    if (!peer->enc || !peer->plain) {
        FreeCredentialsHandle(&peer->cred);
        snprintf(peer->error, sizeof(peer->error), "out of memory");
        return 0;
    }
    for (;;) {
        SecBuffer in[2], out[1];
        SecBufferDesc inDesc, outDesc;
        unsigned long attrs = 0;
        in[0].BufferType = SECBUFFER_TOKEN;
        in[0].pvBuffer = peer->enc;
        in[0].cbBuffer = (unsigned long) peer->encLen;
        in[1].BufferType = SECBUFFER_EMPTY;
        in[1].pvBuffer = NULL;
        in[1].cbBuffer = 0;
        inDesc.ulVersion = SECBUFFER_VERSION;
        inDesc.cBuffers = 2;
        inDesc.pBuffers = in;
        out[0].BufferType = SECBUFFER_TOKEN;
        out[0].pvBuffer = NULL;
        out[0].cbBuffer = 0;
        outDesc.ulVersion = SECBUFFER_VERSION;
        outDesc.cBuffers = 1;
        outDesc.pBuffers = out;
        st = InitializeSecurityContextW(&peer->cred, first ? NULL : &peer->ctx, whost,
                ISC_REQ_SEQUENCE_DETECT | ISC_REQ_REPLAY_DETECT | ISC_REQ_CONFIDENTIALITY
                    | ISC_REQ_ALLOCATE_MEMORY | ISC_REQ_STREAM | ISC_REQ_EXTENDED_ERROR,
                0, 0, first ? NULL : &inDesc, 0, &peer->ctx, &outDesc, &attrs, NULL);
        if (st == SEC_E_OK || st == SEC_I_CONTINUE_NEEDED || !first) {
            haveCtx = 1;
        }
        first = 0;
        if (out[0].cbBuffer > 0 && out[0].pvBuffer != NULL) {
            int sent = cn1SockSendAll(peer->s, (const char*) out[0].pvBuffer, (int) out[0].cbBuffer);
            FreeContextBuffer(out[0].pvBuffer);
            if (sent < 0) {
                snprintf(peer->error, sizeof(peer->error), "TLS handshake: send failed (%d)", WSAGetLastError());
                if (haveCtx) {
                    DeleteSecurityContext(&peer->ctx);
                }
                break;
            }
        }
        if (st == SEC_I_INCOMPLETE_CREDENTIALS) {
            /* The server asked for an optional client certificate. There is
             * none (SCH_CRED_NO_DEFAULT_CREDS), and calling again with the same
             * input continues the handshake without one. */
            continue;
        }
        if (st == SEC_E_INCOMPLETE_MESSAGE) {
            int r = cn1TlsRecvMore(peer, timeout);
            if (r <= 0) {
                snprintf(peer->error, sizeof(peer->error), r == 0 ? "TLS handshake timed out" : "TLS handshake: connection closed");
                if (haveCtx) {
                    DeleteSecurityContext(&peer->ctx);
                }
                break;
            }
            continue;
        }
        if (st == SEC_E_OK || st == SEC_I_CONTINUE_NEEDED) {
            /* What the token did not consume belongs to the next step (or, at
             * the end, is the first application data). */
            if (in[1].BufferType == SECBUFFER_EXTRA && in[1].cbBuffer > 0) {
                memmove(peer->enc, peer->enc + peer->encLen - in[1].cbBuffer, in[1].cbBuffer);
                peer->encLen = (int) in[1].cbBuffer;
            } else {
                peer->encLen = 0;
            }
            if (st == SEC_E_OK) {
                if (!cn1TlsVerify(peer, whost)) {
                    DeleteSecurityContext(&peer->ctx);
                    break;
                }
                if (QueryContextAttributesW(&peer->ctx, SECPKG_ATTR_STREAM_SIZES, &peer->sizes) != SEC_E_OK) {
                    snprintf(peer->error, sizeof(peer->error), "TLS: no stream sizes");
                    DeleteSecurityContext(&peer->ctx);
                    break;
                }
                InitializeCriticalSection(&peer->readLock);
                InitializeCriticalSection(&peer->writeLock);
                InitializeCriticalSection(&peer->ctxLock);
                peer->plainPos = peer->plainLen = 0;
                peer->tls = 1;
                return 1;
            }
            if (peer->encLen == 0) {
                int r = cn1TlsRecvMore(peer, timeout);
                if (r <= 0) {
                    snprintf(peer->error, sizeof(peer->error), r == 0 ? "TLS handshake timed out" : "TLS handshake: connection closed");
                    DeleteSecurityContext(&peer->ctx);
                    break;
                }
            }
            continue;
        }
        cn1TlsSetError(peer, "TLS handshake failed", st);
        if (haveCtx) {
            DeleteSecurityContext(&peer->ctx);
        }
        break;
    }
    FreeCredentialsHandle(&peer->cred);
    free(peer->enc);
    free(peer->plain);
    peer->enc = NULL;
    peer->plain = NULL;
    return 0;
}

JAVA_LONG com_codename1_impl_windows_WindowsNative_socketConnect___java_lang_String_int_int_R_long(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1Arg1, JAVA_INT __cn1Arg2, JAVA_INT __cn1Arg3) {
    const char* host;
    char portStr[16];
    struct addrinfo hints;
    struct addrinfo* result = NULL;
    struct addrinfo* ai;
    SOCKET sock = INVALID_SOCKET;
    CN1Socket* peer;

    if (__cn1Arg1 == JAVA_NULL) {
        return 0;
    }
    cn1SockEnsureStartup();
    host = stringToUTF8(threadStateData, __cn1Arg1);
    /* snprintf, not wsprintfA: user32 is not in the UWP app partition. */
    snprintf(portStr, sizeof(portStr), "%d", (int) __cn1Arg2);

    ZeroMemory(&hints, sizeof(hints));
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;
    hints.ai_protocol = IPPROTO_TCP;
    {
        int gai;
        CN1_YIELD_THREAD;
        gai = getaddrinfo(host, portStr, &hints, &result);
        CN1_RESUME_THREAD;
        if (gai != 0) {
            cn1WindowsLog("socketConnect: getaddrinfo failed");
            return 0;
        }
    }

    for (ai = result; ai != NULL; ai = ai->ai_next) {
        sock = socket(ai->ai_family, ai->ai_socktype, ai->ai_protocol);
        if (sock == INVALID_SOCKET) {
            continue;
        }
        if (__cn1Arg3 > 0) {
            /* Non-blocking connect with a select() timeout, then restore
             * blocking mode for the synchronous read/write the port uses. */
            u_long nonblock = 1;
            ioctlsocket(sock, FIONBIO, &nonblock);
            connect(sock, ai->ai_addr, (int) ai->ai_addrlen);
            fd_set writable;
            struct timeval tv;
            FD_ZERO(&writable);
            FD_SET(sock, &writable);
            tv.tv_sec = __cn1Arg3 / 1000;
            tv.tv_usec = (__cn1Arg3 % 1000) * 1000;
            /* select() blocks up to the connect timeout; yield the thread state
             * so a concurrent GC stop-the-world is not held up waiting for this
             * (lightweight) connect thread -- otherwise the whole VM can stall,
             * and the connect never completes within the suite. */
            int sel;
            CN1_YIELD_THREAD;
            sel = select(0, NULL, &writable, NULL, &tv);
            CN1_RESUME_THREAD;
            if (sel == 1) {
                u_long blocking = 0;
                ioctlsocket(sock, FIONBIO, &blocking);
                break;
            }
            closesocket(sock);
            sock = INVALID_SOCKET;
        } else {
            if (connect(sock, ai->ai_addr, (int) ai->ai_addrlen) == 0) {
                break;
            }
            closesocket(sock);
            sock = INVALID_SOCKET;
        }
    }
    freeaddrinfo(result);

    if (sock == INVALID_SOCKET) {
        cn1WindowsLog("socketConnect: connect failed");
        return 0;
    }
    peer = (CN1Socket*) calloc(1, sizeof(CN1Socket));
    if (peer == NULL) {
        closesocket(sock);
        return 0;
    }
    peer->s = sock;
    peer->errorCode = 0;
    return (JAVA_LONG) (intptr_t) peer;
}

JAVA_INT com_codename1_impl_windows_WindowsNative_socketRead___long_byte_1ARRAY_int_int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1, JAVA_OBJECT __cn1Arg2, JAVA_INT __cn1Arg3, JAVA_INT __cn1Arg4) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    JAVA_ARRAY_BYTE* data;
    int n;
    if (peer == NULL || __cn1Arg2 == JAVA_NULL || __cn1Arg4 <= 0) {
        return -1;
    }
    data = (JAVA_ARRAY_BYTE*) CN1_ARRAY_DATA(__cn1Arg2);
    /* recv blocks; yield the thread state so the GC is not held up by it. */
    CN1_YIELD_THREAD;
    if (peer->tls) {
        EnterCriticalSection(&peer->readLock);
        n = cn1TlsRead(peer, (char*) (data + __cn1Arg3), (int) __cn1Arg4);
        LeaveCriticalSection(&peer->readLock);
        if (n == -1) {
            n = SOCKET_ERROR;
            if (peer->errorCode == 0) {
                peer->errorCode = -1;
            }
        }
    } else if (cn1SockWaitReadable(peer->s, peer->readTimeout) == 0) {
        n = CN1_TLS_TIMEOUT;
    } else {
        n = recv(peer->s, (char*) (data + __cn1Arg3), (int) __cn1Arg4, 0);
    }
    CN1_RESUME_THREAD;
    /* Keep the buffer ARRAY OBJECT reachable across the parked recv. Only `data` (an
     * interior pointer to the array body) is used above, so the optimizer is free to drop
     * __cn1Arg2; the concurrent GC scans this parked thread and, finding no root to the
     * buffer, sweeps it mid-read -> the observed WindowsSocket_SocketInput use-after-free
     * (0xC0000005 on the cn1ss WebSocket reader). The volatile sink forces __cn1Arg2 to stay
     * live through the recv so the conservative stack/register scan resolves it. */
    CN1_SOCKET_KEEP_ALIVE(__cn1Arg2);
    if (n == CN1_TLS_TIMEOUT) {
        return 0; /* the read timeout passed; the socket is still usable */
    }
    if (n == 0) {
        return -1; /* peer closed */
    }
    if (n == SOCKET_ERROR) {
        if (!peer->tls) {
            peer->errorCode = WSAGetLastError();
        }
        return -1;
    }
    return (JAVA_INT) n;
}

JAVA_INT com_codename1_impl_windows_WindowsNative_socketWrite___long_byte_1ARRAY_int_int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1, JAVA_OBJECT __cn1Arg2, JAVA_INT __cn1Arg3, JAVA_INT __cn1Arg4) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    JAVA_ARRAY_BYTE* data;
    int sent = 0;
    if (peer == NULL || __cn1Arg2 == JAVA_NULL || __cn1Arg4 <= 0) {
        return 0;
    }
    data = (JAVA_ARRAY_BYTE*) CN1_ARRAY_DATA(__cn1Arg2);
    /* Parked for the whole write, lock acquisition included: the writeLock holder
       blocks in send() (inside cn1TlsWrite), so a second writer queued on the lock
       waits as long as the first one's send. Nothing below touches Java. */
    CN1_YIELD_THREAD;
    if (peer->tls) {
        EnterCriticalSection(&peer->writeLock); // cn1-blocking: parked above; the holder blocks in send
        sent = cn1TlsWrite(peer, (const char*) (data + __cn1Arg3), (int) __cn1Arg4);
        LeaveCriticalSection(&peer->writeLock);
    } else {
        while (sent < __cn1Arg4) {
            int n = send(peer->s, (char*) (data + __cn1Arg3 + sent), (int) (__cn1Arg4 - sent), 0);
            if (n == SOCKET_ERROR) {
                peer->errorCode = WSAGetLastError();
                sent = -1;
                break;
            }
            sent += n;
        }
    }
    CN1_RESUME_THREAD;
    /* Keep the buffer array reachable across the parked send, as socketRead does:
       only the interior pointer `data` is used above. */
    CN1_SOCKET_KEEP_ALIVE(__cn1Arg2);
    return (JAVA_INT) sent;
}

JAVA_INT com_codename1_impl_windows_WindowsNative_socketAvailable___long_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    u_long avail = 0;
    if (peer == NULL) {
        return 0;
    }
    if (peer->tls) {
        /* Only decrypted bytes: the socket's count is ciphertext. */
        return (JAVA_INT) (peer->plainLen - peer->plainPos);
    }
    if (ioctlsocket(peer->s, FIONREAD, &avail) == SOCKET_ERROR) {
        return 0;
    }
    return (JAVA_INT) avail;
}

JAVA_VOID com_codename1_impl_windows_WindowsNative_socketClose___long(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    if (peer == NULL) {
        return;
    }
    if (peer->s != INVALID_SOCKET) {
        shutdown(peer->s, SD_BOTH);
        closesocket(peer->s);
        peer->s = INVALID_SOCKET;
    }
    cn1TlsFree(peer);
    free(peer);
}

JAVA_INT com_codename1_impl_windows_WindowsNative_socketErrorCode___long_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    return peer == NULL ? -1 : (JAVA_INT) peer->errorCode;
}

JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_socketConnected___long_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    return (peer != NULL && peer->s != INVALID_SOCKET) ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_OBJECT com_codename1_impl_windows_WindowsNative_getHostOrIP___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    char name[256];
    cn1SockEnsureStartup();
    if (gethostname(name, sizeof(name)) != 0) {
        return JAVA_NULL;
    }
    return newStringFromCString(threadStateData, name);
}

JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_socketStartTls___long_java_lang_String_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1, JAVA_OBJECT __cn1Arg2) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    const char* host;
    int ok;
    if (peer == NULL || peer->s == INVALID_SOCKET) {
        return JAVA_FALSE;
    }
    if (__cn1Arg2 == JAVA_NULL || peer->tls) {
        snprintf(peer->error, sizeof(peer->error), peer->tls ? "TLS already started" : "TLS needs a host name");
        return JAVA_FALSE;
    }
    host = stringToUTF8(threadStateData, __cn1Arg2);
    CN1_YIELD_THREAD;
    ok = cn1TlsHandshake(peer, host);
    CN1_RESUME_THREAD;
    CN1_SOCKET_KEEP_ALIVE(__cn1Arg2);
    return ok ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_VOID com_codename1_impl_windows_WindowsNative_socketSetReadTimeout___long_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1, JAVA_INT __cn1Arg2) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    if (peer != NULL) {
        peer->readTimeout = __cn1Arg2 > 0 ? __cn1Arg2 : 0;
    }
}

JAVA_OBJECT com_codename1_impl_windows_WindowsNative_socketErrorMessage___long_R_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG __cn1Arg1) {
    CN1Socket* peer = (CN1Socket*) (intptr_t) __cn1Arg1;
    if (peer == NULL || peer->error[0] == 0) {
        return JAVA_NULL;
    }
    return newStringFromCString(threadStateData, peer->error);
}

#endif /* _WIN32 */
