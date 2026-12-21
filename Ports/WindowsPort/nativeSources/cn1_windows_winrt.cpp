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
 * WinRT-backed services for the Windows port: biometric (Windows Hello), location,
 * contacts and system share. WinRT is consumed through the WRL ABI projection
 * (RoGetActivationFactory / RoActivateInstance + the ABI:: interfaces), the same
 * COM-based mechanism the Media Foundation layer already uses -- no C++/WinRT
 * (cppwinrt) projection headers are required, and runtimeobject.lib is linked
 * unconditionally. The WinRT ABI headers + runtimeobject ship in every Windows
 * SDK the port builds against, including the xwin-laid-out SDK used by the
 * Windows-free Linux cross-compile (verified by that CI leg compiling this file).
 *
 * Each bridge still degrades honestly at RUNTIME -- a missing device, disabled
 * Windows setting or denied permission surfaces as false / null (never fabricated
 * data) -- which is what the matching CN1 capability reports as "unsupported".
 */

#ifdef _WIN32

#include "cn1_windows.h"

#include <roapi.h>
#include <windows.ui.viewmanagement.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wrl.h>
#include <wrl/event.h>
#include <wrl/wrappers/corewrappers.h>
#include <windows.foundation.h>
#include <windows.foundation.collections.h>
#include <windows.security.credentials.ui.h>
#include <windows.devices.geolocation.h>
#include <windows.applicationmodel.contacts.h>
#include <windows.applicationmodel.datatransfer.h>
#if !defined(CN1_WINDOWS_UWP)
#include <shobjidl_core.h>   /* IDataTransferManagerInterop */
#endif

using namespace ABI::Windows::Foundation;
using namespace ABI::Windows::Foundation::Collections;
using namespace ABI::Windows::Security::Credentials::UI;
using namespace ABI::Windows::Devices::Geolocation;
using namespace ABI::Windows::ApplicationModel::Contacts;
using namespace ABI::Windows::ApplicationModel::DataTransfer;
using namespace Microsoft::WRL;
using namespace Microsoft::WRL::Wrappers;

/* IGeocoordinate's direct lat/lon/altitude getters are marked deprecated (the
 * docs steer toward Point.Position), but they remain functional and are far
 * simpler than the IGeocoordinateWithPoint -> IGeopoint -> BasicGeoposition path;
 * silence the deprecation noise rather than take the heavier path. */
#pragma clang diagnostic ignored "-Wdeprecated-declarations"

/* Blocks the calling (CN1 worker) thread until a WinRT IAsyncOperation<T>
 * completes, then fetches its result. Used for the inherently-async WinRT APIs;
 * callers invoke these natives off the EDT (via AsyncResource) so blocking is
 * fine. TOp is the operation's logical result type (a value type, or a
 * runtimeclass -- for which GetResults yields the ABI *interface* pointer, so the
 * result pointer type TResultPtr is kept separate from TOp). */
template <typename TOp, typename TResultPtr>
static HRESULT cn1AwaitOp(IAsyncOperation<TOp>* op, TResultPtr result) {
    Event done(CreateEventExW(nullptr, nullptr, 0, EVENT_ALL_ACCESS));
    if (!done.IsValid()) {
        return E_FAIL;
    }
    HRESULT hr = op->put_Completed(Callback<IAsyncOperationCompletedHandler<TOp>>(
            [&done](IAsyncOperation<TOp>*, AsyncStatus) {
                SetEvent(done.Get());
                return S_OK;
            }).Get());
    if (FAILED(hr)) {
        return hr;
    }
    CN1_YIELD_THREAD;
    WaitForSingleObject(done.Get(), 120000);
    CN1_RESUME_THREAD;
    return op->GetResults(result);
}

/* Ensures the WinRT runtime is initialised on this thread (multi-threaded
 * apartment). Refcounted by the OS; paired RoUninitialize is intentionally
 * skipped -- the CN1 worker threads are short-lived and re-initialise cheaply. */
static void cn1WinRtInit() {
    RoInitialize(RO_INIT_MULTITHREADED);
}

/* A minimal growable UTF-8 byte buffer. The port avoids the C++ STL (the MSVC STL
 * headers hard-require a very recent Clang, which the cross-compile toolchain may
 * predate), so contacts/share string building uses this instead of std::string. */
typedef struct CN1Buf {
    char* data;
    size_t len;
    size_t cap;
} CN1Buf;

static void cn1BufInit(CN1Buf* b) {
    b->data = NULL;
    b->len = 0;
    b->cap = 0;
}

static void cn1BufAppendBytes(CN1Buf* b, const char* src, size_t n) {
    if (b->len + n + 1 > b->cap) {
        size_t want = (b->cap == 0 ? 256 : b->cap * 2);
        while (want < b->len + n + 1) {
            want *= 2;
        }
        char* grown = (char*) realloc(b->data, want);
        if (grown == NULL) {
            return;
        }
        b->data = grown;
        b->cap = want;
    }
    if (src != NULL && n > 0) {
        memcpy(b->data + b->len, src, n);
    }
    b->len += n;
    b->data[b->len] = 0;
}

static void cn1BufAppendChar(CN1Buf* b, char c) {
    cn1BufAppendBytes(b, &c, 1);
}

/* Appends the UTF-8 bytes of an HSTRING to the buffer (empty HSTRING -> nothing). */
static void cn1AppendHString(CN1Buf* out, HSTRING h) {
    UINT32 len = 0;
    PCWSTR w = WindowsGetStringRawBuffer(h, &len);
    if (w == NULL || len == 0) {
        return;
    }
    int n = WideCharToMultiByte(CP_UTF8, 0, w, (int) len, NULL, 0, NULL, NULL);
    if (n <= 0) {
        return;
    }
    char* tmp = (char*) malloc((size_t) n);
    if (tmp == NULL) {
        return;
    }
    WideCharToMultiByte(CP_UTF8, 0, w, (int) len, tmp, n, NULL, NULL);
    cn1BufAppendBytes(out, tmp, (size_t) n);
    free(tmp);
}

extern "C" {

/* ------------------------------------------------------------- biometric
 *
 * Maps Windows Hello (UserConsentVerifier) to com.codename1.security.Biometrics.
 * Returns the UserConsentVerifierAvailability enum: 0 Available, 1
 * DeviceNotPresent, 2 NotConfiguredForUser, 3 DisabledByPolicy, 4 DeviceBusy.
 * The Java side treats 0 as supported+ready; anything else degrades honestly. */
JAVA_INT com_codename1_impl_windows_WindowsNative_biometricAvailability___R_int(CODENAME_ONE_THREAD_STATE) {
    cn1WinRtInit();
    ComPtr<IUserConsentVerifierStatics> statics;
    HRESULT hr = RoGetActivationFactory(
            HStringReference(RuntimeClass_Windows_Security_Credentials_UI_UserConsentVerifier).Get(),
            IID_PPV_ARGS(&statics));
    if (FAILED(hr)) {
        return 1; /* DeviceNotPresent */
    }
    ComPtr<IAsyncOperation<UserConsentVerifierAvailability>> op;
    if (FAILED(statics->CheckAvailabilityAsync(&op))) {
        return 1;
    }
    UserConsentVerifierAvailability avail = UserConsentVerifierAvailability_DeviceNotPresent;
    if (FAILED(cn1AwaitOp(op.Get(), &avail))) {
        return 1;
    }
    return (JAVA_INT) avail;
}

/* Shows the Windows Hello consent prompt with the given reason; returns true
 * when the user is verified. */
JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_biometricAuthenticate___java_lang_String_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT message) {
    cn1WinRtInit();
    ComPtr<IUserConsentVerifierStatics> statics;
    HRESULT hr = RoGetActivationFactory(
            HStringReference(RuntimeClass_Windows_Security_Credentials_UI_UserConsentVerifier).Get(),
            IID_PPV_ARGS(&statics));
    if (FAILED(hr)) {
        return JAVA_FALSE;
    }
    WCHAR* msg = message != JAVA_NULL ? cn1WinJavaStringToWide(threadStateData, message, NULL) : NULL;
    HString reason;
    WindowsCreateString(msg != NULL ? msg : L"Authenticate",
            (UINT32) (msg != NULL ? wcslen(msg) : 12), reason.GetAddressOf());
    if (msg != NULL) {
        free(msg);
    }
    ComPtr<IAsyncOperation<UserConsentVerificationResult>> op;
    if (FAILED(statics->RequestVerificationAsync(reason.Get(), &op))) {
        return JAVA_FALSE;
    }
    UserConsentVerificationResult result = UserConsentVerificationResult_Canceled;
    if (FAILED(cn1AwaitOp(op.Get(), &result))) {
        return JAVA_FALSE;
    }
    return result == UserConsentVerificationResult_Verified ? JAVA_TRUE : JAVA_FALSE;
}

/* -------------------------------------------------------------- location
 *
 * Maps Windows.Devices.Geolocation.Geolocator to LocationManager. Fills `out`
 * with [latitude, longitude, accuracy(m), altitude(m), direction(deg),
 * velocity(m/s)] and returns true; false when location is unavailable / disabled
 * (Windows location off or permission denied) so the port reports unsupported
 * honestly rather than fabricating a position. */
JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_locationGetCurrent___double_1ARRAY_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT outArr) {
    if (outArr == JAVA_NULL) {
        return JAVA_FALSE;
    }
    cn1WinRtInit();
    ComPtr<IInspectable> inspectable;
    HRESULT hr = RoActivateInstance(
            HStringReference(RuntimeClass_Windows_Devices_Geolocation_Geolocator).Get(), &inspectable);
    if (FAILED(hr)) {
        return JAVA_FALSE;
    }
    ComPtr<IGeolocator> geo;
    if (FAILED(inspectable.As(&geo))) {
        return JAVA_FALSE;
    }
    ComPtr<IAsyncOperation<Geoposition*>> op;
    if (FAILED(geo->GetGeopositionAsync(&op))) {
        return JAVA_FALSE;
    }
    ComPtr<IGeoposition> pos;
    if (FAILED(cn1AwaitOp(op.Get(), pos.GetAddressOf())) || !pos) {
        return JAVA_FALSE;
    }
    ComPtr<IGeocoordinate> coord;
    if (FAILED(pos->get_Coordinate(&coord)) || !coord) {
        return JAVA_FALSE;
    }
    DOUBLE latitude = 0, longitude = 0, altitude = 0, accuracy = 0;
    coord->get_Latitude(&latitude);
    coord->get_Longitude(&longitude);
    coord->get_Accuracy(&accuracy);
    ComPtr<IReference<double>> altRef;
    if (SUCCEEDED(coord->get_Altitude(&altRef)) && altRef) {
        altRef->get_Value(&altitude);
    }
    /* Heading / Speed are IReference<double> (may be null when stationary). */
    double heading = 0, speed = 0;
    ComPtr<IReference<double>> headingRef;
    if (SUCCEEDED(coord->get_Heading(&headingRef)) && headingRef) {
        headingRef->get_Value(&heading);
    }
    ComPtr<IReference<double>> speedRef;
    if (SUCCEEDED(coord->get_Speed(&speedRef)) && speedRef) {
        speedRef->get_Value(&speed);
    }
    JAVA_ARRAY arr = (JAVA_ARRAY) outArr;
    double* out = (double*) CN1_ARRAY_DATA(arr);
    int n = arr->length;
    if (n > 0) { out[0] = latitude; }
    if (n > 1) { out[1] = longitude; }
    if (n > 2) { out[2] = accuracy; }
    if (n > 3) { out[3] = altitude; }
    if (n > 4) { out[4] = heading; }
    if (n > 5) { out[5] = speed; }
    return JAVA_TRUE;
}

/* -------------------------------------------------------------- contacts
 *
 * Reads the user's contacts via the WinRT ContactStore and returns them as a
 * single record-delimited blob: each contact is "id US name US phone US email"
 * (field separator 0x1F, record separator 0x1E). The Java side parses it into CN1
 * Contact objects. One native call avoids a chatty per-field bridge. Returns null
 * when the store is inaccessible (access denied) and an empty string when the
 * store simply has no contacts -- both honest, never fabricated. */
JAVA_OBJECT com_codename1_impl_windows_WindowsNative_contactsGetAll___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    cn1WinRtInit();
    ComPtr<IContactManagerStatics2> statics;
    if (FAILED(RoGetActivationFactory(
            HStringReference(RuntimeClass_Windows_ApplicationModel_Contacts_ContactManager).Get(),
            IID_PPV_ARGS(&statics)))) {
        return JAVA_NULL;
    }
    ComPtr<IAsyncOperation<ContactStore*>> storeOp;
    if (FAILED(statics->RequestStoreAsync(&storeOp))) {
        return JAVA_NULL;
    }
    ComPtr<IContactStore> store;
    if (FAILED(cn1AwaitOp(storeOp.Get(), store.GetAddressOf())) || !store) {
        return JAVA_NULL;
    }
    ComPtr<IAsyncOperation<IVectorView<Contact*>*>> findOp;
    if (FAILED(store->FindContactsAsync(&findOp))) {
        return JAVA_NULL;
    }
    ComPtr<IVectorView<Contact*>> contacts;
    if (FAILED(cn1AwaitOp(findOp.Get(), contacts.GetAddressOf())) || !contacts) {
        return JAVA_NULL;
    }
    unsigned int size = 0;
    contacts->get_Size(&size);
    CN1Buf blob;
    cn1BufInit(&blob);
    for (unsigned int i = 0; i < size; i++) {
        ComPtr<IContact> c;
        if (FAILED(contacts->GetAt(i, &c)) || !c) {
            continue;
        }
        if (i > 0) {
            cn1BufAppendChar(&blob, '\x1e');
        }
        /* Name is on the base IContact; Id / Phones / Emails on IContact2. */
        HString name;
        c->get_Name(name.GetAddressOf());
        ComPtr<IContact2> c2;
        c.As(&c2);
        HString id;
        if (c2) {
            c2->get_Id(id.GetAddressOf());
        }
        cn1AppendHString(&blob, id.Get());
        cn1BufAppendChar(&blob, '\x1f');
        cn1AppendHString(&blob, name.Get());
        cn1BufAppendChar(&blob, '\x1f');
        /* first phone number */
        if (c2) {
            ComPtr<IVector<ContactPhone*>> phones;
            if (SUCCEEDED(c2->get_Phones(&phones)) && phones) {
                unsigned int pn = 0;
                phones->get_Size(&pn);
                if (pn > 0) {
                    ComPtr<IContactPhone> phone;
                    if (SUCCEEDED(phones->GetAt(0, &phone)) && phone) {
                        HString num;
                        phone->get_Number(num.GetAddressOf());
                        cn1AppendHString(&blob, num.Get());
                    }
                }
            }
        }
        cn1BufAppendChar(&blob, '\x1f');
        /* first email */
        if (c2) {
            ComPtr<IVector<ContactEmail*>> emails;
            if (SUCCEEDED(c2->get_Emails(&emails)) && emails) {
                unsigned int en = 0;
                emails->get_Size(&en);
                if (en > 0) {
                    ComPtr<IContactEmail> email;
                    if (SUCCEEDED(emails->GetAt(0, &email)) && email) {
                        HString addr;
                        email->get_Address(addr.GetAddressOf());
                        cn1AppendHString(&blob, addr.Get());
                    }
                }
            }
        }
    }
    {
        JAVA_OBJECT s = newStringFromCString(threadStateData, blob.data != NULL ? blob.data : "");
        free(blob.data);
        return s;
    }
}

#if !defined(CN1_WINDOWS_UWP) /* uwp: desktop only */
/* Share goes through the HWND interop bridge, which a UWP app has no use for;
 * scripts/gen-windows-uwp-stubs.py stubs shareText there. */
/* ----------------------------------------------------------------- share
 *
 * System share via the WinRT DataTransferManager. ShowShareUIForWindow needs the
 * app's HWND (via the IDataTransferManagerInterop bridge, the unpackaged-Win32
 * path) and must run on the window's own thread, so shareText posts WM_CN1_SHARE
 * and cn1WinShareHandleMessage runs here on the pump thread. The text/title are
 * stashed in file-static state read by the (same-thread) DataRequested handler.
 * Shares text (the common case); image-file sharing is a later addition. */
static WCHAR* g_shareTextW = NULL;
static WCHAR* g_shareTitleW = NULL;
static bool g_shareHandlerRegistered = false;
static ComPtr<IDataTransferManager> g_shareDtm;

void cn1WinShareHandleMessage(WPARAM wParam) {
    /* wParam carries [textW, titleW] allocated by the caller; take ownership. */
    WCHAR** data = (WCHAR**) wParam;
    if (g_shareTextW != NULL) { free(g_shareTextW); }
    if (g_shareTitleW != NULL) { free(g_shareTitleW); }
    g_shareTextW = data[0];
    g_shareTitleW = data[1];
    free(data);
    if (cn1Win.hwnd == NULL) {
        return;
    }
    cn1WinRtInit();
    ComPtr<IDataTransferManagerInterop> interop;
    if (FAILED(RoGetActivationFactory(
            HStringReference(RuntimeClass_Windows_ApplicationModel_DataTransfer_DataTransferManager).Get(),
            IID_PPV_ARGS(&interop)))) {
        return;
    }
    if (!g_shareHandlerRegistered) {
        if (FAILED(interop->GetForWindow(cn1Win.hwnd, IID_PPV_ARGS(&g_shareDtm))) || !g_shareDtm) {
            return;
        }
        EventRegistrationToken token;
        g_shareDtm->add_DataRequested(
            Callback<ITypedEventHandler<DataTransferManager*, DataRequestedEventArgs*>>(
                [](IDataTransferManager*, IDataRequestedEventArgs* args) -> HRESULT {
                    ComPtr<IDataRequest> req;
                    if (FAILED(args->get_Request(&req)) || !req) {
                        return S_OK;
                    }
                    ComPtr<IDataPackage> pkg;
                    if (FAILED(req->get_Data(&pkg)) || !pkg) {
                        return S_OK;
                    }
                    ComPtr<IDataPackagePropertySet> props;
                    if (SUCCEEDED(pkg->get_Properties(&props)) && props) {
                        props->put_Title(HStringReference(
                                (g_shareTitleW != NULL && g_shareTitleW[0] != 0) ? g_shareTitleW : L"Share").Get());
                    }
                    pkg->SetText(HStringReference(g_shareTextW != NULL ? g_shareTextW : L"").Get());
                    return S_OK;
                }).Get(),
            &token);
        g_shareHandlerRegistered = true;
    }
    interop->ShowShareUIForWindow(cn1Win.hwnd);
}

/* Java bridge: marshals the share request to the window thread. Returns false in
 * headless mode (no host window). */
JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_shareText___java_lang_String_java_lang_String_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT textObj, JAVA_OBJECT titleObj) {
    if (cn1Win.hwnd == NULL) {
        return JAVA_FALSE;
    }
    WCHAR** data = (WCHAR**) malloc(2 * sizeof(WCHAR*));
    if (data == NULL) {
        return JAVA_FALSE;
    }
    data[0] = textObj != JAVA_NULL ? cn1WinJavaStringToWide(threadStateData, textObj, NULL) : NULL;
    data[1] = titleObj != JAVA_NULL ? cn1WinJavaStringToWide(threadStateData, titleObj, NULL) : NULL;
    PostMessageW(cn1Win.hwnd, WM_CN1_SHARE, (WPARAM) data, 0);
    return JAVA_TRUE;
}

#endif /* uwp: end desktop only */

/* UISettings provides the user's actual accent palette. Keep initialization balanced:
   this query runs repeatedly on the long-lived EDT, unlike short-lived worker bridges. */
JAVA_OBJECT com_codename1_impl_windows_WindowsNative_nativeThemeSettings___R_java_lang_String(
        CODENAME_ONE_THREAD_STATE) {
    using namespace ABI::Windows::UI::ViewManagement;
    CN1Buf buffer;
    cn1BufInit(&buffer);
#if !defined(CN1_WINDOWS_UWP) /* no system metrics or classic palette in the app container */
    NONCLIENTMETRICSW metrics = {};
    metrics.cbSize = sizeof(metrics);
    if (SystemParametersInfoW(SPI_GETNONCLIENTMETRICS, sizeof(metrics), &metrics, 0)) {
        char family[256];
        int count = WideCharToMultiByte(CP_UTF8, 0, metrics.lfMessageFont.lfFaceName, -1,
                family, sizeof(family), NULL, NULL);
        // SPI_GETNONCLIENTMETRICS already returns lfHeight in pixels at the
        // caller's DPI, the same coordinate system used by screenDpi(). Do not
        // normalize it to 96 DPI: CN1 fonts consume device pixels directly.
        float size = (float)abs(metrics.lfMessageFont.lfHeight);
        if (count > 0 && size > 0) {
            char line[320];
            snprintf(line, sizeof(line), "fontFamily=%s\nfontSize=%g\n", family, size);
            cn1BufAppendBytes(&buffer, line, strlen(line));
        }
    }
#endif
    HRESULT initialized = RoInitialize(RO_INIT_MULTITHREADED);
    {
        ComPtr<IInspectable> instance;
        ComPtr<IUISettings3> settings;
        if (SUCCEEDED(RoActivateInstance(HStringReference(RuntimeClass_Windows_UI_ViewManagement_UISettings).Get(),
                &instance)) && SUCCEEDED(instance.As(&settings))) {
            const char* tokens[] = {"accent-color", "accent-color-dark", "selection-color", "selection-color-dark"};
            UIColorType types[] = {UIColorType_Accent, UIColorType_AccentLight2, UIColorType_Accent, UIColorType_AccentLight2};
            for (int i = 0; i < 4; ++i) {
                ABI::Windows::UI::Color color;
                if (SUCCEEDED(settings->GetColorValue(types[i], &color))) {
                    char line[96];
                    snprintf(line, sizeof(line), "%s=%02x%02x%02x\n", tokens[i], color.R, color.G, color.B);
                    cn1BufAppendBytes(&buffer, line, strlen(line));
                }
            }
        }
    }
    if (SUCCEEDED(initialized)) RoUninitialize();
    /* GetSysColor describes the classic/high-contrast palette, not Fluent dark surfaces.
       Use these semantic colors only for high contrast; normal Fluent keeps its surfaces. */
#if !defined(CN1_WINDOWS_UWP)
    HIGHCONTRASTW contrast = {};
    contrast.cbSize = sizeof(contrast);
    if (SystemParametersInfoW(SPI_GETHIGHCONTRAST, sizeof(contrast), &contrast, 0)
            && (contrast.dwFlags & HCF_HIGHCONTRASTON)) {
        const char* tokens[] = {"window-bg-color", "view-bg-color", "control-bg-color", "text-color",
            "text-secondary-color", "selection-color", "accent-color", "accent-fg-color"};
        int indices[] = {COLOR_WINDOW, COLOR_WINDOW, COLOR_BTNFACE, COLOR_WINDOWTEXT,
            COLOR_GRAYTEXT, COLOR_HIGHLIGHT, COLOR_HIGHLIGHT, COLOR_HIGHLIGHTTEXT};
        for (int i = 0; i < 8; ++i) {
            COLORREF color = GetSysColor(indices[i]);
            char line[128];
            for (int dark = 0; dark < 2; ++dark) {
                snprintf(line, sizeof(line), "%s%s=%02x%02x%02x\n", tokens[i], dark ? "-dark" : "",
                    GetRValue(color), GetGValue(color), GetBValue(color));
                cn1BufAppendBytes(&buffer, line, strlen(line));
            }
        }
    }
#endif
    JAVA_OBJECT result = newStringFromCString(threadStateData, buffer.data ? buffer.data : "");
    free(buffer.data);
    return result;
}

} /* extern "C" */

#endif /* _WIN32 */
