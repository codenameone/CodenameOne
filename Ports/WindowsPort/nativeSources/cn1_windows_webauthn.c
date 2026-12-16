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
 * Passkeys (com.codename1.io.webauthn) on Windows, over webauthn.dll.
 *
 * The DLL is loaded on first use with LoadLibraryW, never linked: it ships
 * with Windows 10 1903 and later, and an import of it would stop the
 * application from starting on anything older. Without it webauthnAvailable
 * answers false and WebAuthnClient reports the platform unsupported.
 *
 * JSON stays on the Java side (WebAuthnNativeImpl): this file takes flat
 * byte arrays and strings, fills the WEBAUTHN_* structs, makes the one
 * blocking call and returns the raw outputs concatenated in one byte[] with
 * their lengths in an int[]. out[0] is always the HRESULT.
 *
 * Struct versions are chosen from WebAuthNGetApiVersionNumber(), not the
 * header's CURRENT_VERSION, so an older webauthn.dll is never handed a
 * layout it does not know.
 */

#include "cn1_windows.h"

#if defined(_WIN32) && !defined(CN1_WINDOWS_UWP) /* desktop only: stubbed for UWP in cn1_windows_uwp_stubs.cpp */

#include <windows.h>
#include <webauthn.h>
#include <stdlib.h>
#include <string.h>

typedef DWORD (WINAPI *cn1WaVersionFn)(void);
typedef HRESULT (WINAPI *cn1WaMakeFn)(HWND, PCWEBAUTHN_RP_ENTITY_INFORMATION,
        PCWEBAUTHN_USER_ENTITY_INFORMATION, PCWEBAUTHN_COSE_CREDENTIAL_PARAMETERS,
        PCWEBAUTHN_CLIENT_DATA, PCWEBAUTHN_AUTHENTICATOR_MAKE_CREDENTIAL_OPTIONS,
        PWEBAUTHN_CREDENTIAL_ATTESTATION*);
typedef HRESULT (WINAPI *cn1WaGetFn)(HWND, LPCWSTR, PCWEBAUTHN_CLIENT_DATA,
        PCWEBAUTHN_AUTHENTICATOR_GET_ASSERTION_OPTIONS, PWEBAUTHN_ASSERTION*);
typedef void (WINAPI *cn1WaFreeAttFn)(PWEBAUTHN_CREDENTIAL_ATTESTATION);
typedef void (WINAPI *cn1WaFreeAsnFn)(PWEBAUTHN_ASSERTION);

static int cn1WaState; /* 1 loaded, 2 unavailable; written once, in cn1WaInit */
static DWORD cn1WaApiVersion;
static cn1WaMakeFn cn1WaMake;
static cn1WaGetFn cn1WaGet;
static cn1WaFreeAttFn cn1WaFreeAtt;
static cn1WaFreeAsnFn cn1WaFreeAsn;
static INIT_ONCE cn1WaOnce = INIT_ONCE_STATIC_INIT;

/* Runs once. InitOnceExecuteOnce publishes every store made here before any
 * caller returns from it, so a thread that sees the state also sees the
 * function pointers -- a plain or volatile flag does not order them on ARM64. */
static BOOL CALLBACK cn1WaInit(PINIT_ONCE once, PVOID param, PVOID *context) {
    HMODULE dll;
    cn1WaVersionFn version;
    (void) once; (void) param; (void) context;
    cn1WaState = 2;
    dll = LoadLibraryW(L"webauthn.dll");
    if (dll == NULL) {
        return TRUE;
    }
    version = (cn1WaVersionFn) (void*) GetProcAddress(dll, "WebAuthNGetApiVersionNumber");
    cn1WaMake = (cn1WaMakeFn) (void*) GetProcAddress(dll, "WebAuthNAuthenticatorMakeCredential");
    cn1WaGet = (cn1WaGetFn) (void*) GetProcAddress(dll, "WebAuthNAuthenticatorGetAssertion");
    cn1WaFreeAtt = (cn1WaFreeAttFn) (void*) GetProcAddress(dll, "WebAuthNFreeCredentialAttestation");
    cn1WaFreeAsn = (cn1WaFreeAsnFn) (void*) GetProcAddress(dll, "WebAuthNFreeAssertion");
    if (version == NULL || cn1WaMake == NULL || cn1WaGet == NULL
            || cn1WaFreeAtt == NULL || cn1WaFreeAsn == NULL) {
        return TRUE;
    }
    cn1WaApiVersion = version();
    if (cn1WaApiVersion >= 1) {
        cn1WaState = 1;
    }
    return TRUE;
}

static int cn1WaLoad(void) {
    InitOnceExecuteOnce(&cn1WaOnce, cn1WaInit, NULL, NULL);
    return cn1WaState == 1;
}

static HWND cn1WaHwnd(void) {
    return cn1Win.hwnd != NULL ? cn1Win.hwnd : GetForegroundWindow();
}

/* Copies a Java byte[] into malloc'd memory so nothing Java is touched while
 * the thread is yielded to the GC. */
static BYTE* cn1WaCopyBytes(JAVA_OBJECT array, DWORD* length) {
    BYTE* copy;
    int n;
    *length = 0;
    if (array == JAVA_NULL) {
        return NULL;
    }
    n = (int) (*(JAVA_ARRAY) array).length;
    copy = (BYTE*) malloc(n > 0 ? (size_t) n : 1);
    if (copy != NULL && n > 0) {
        memcpy(copy, CN1_ARRAY_DATA(array), (size_t) n);
    }
    *length = copy != NULL ? (DWORD) n : 0;
    return copy;
}

static int cn1WaIntLength(JAVA_OBJECT array) {
    return array == JAVA_NULL ? 0 : (int) (*(JAVA_ARRAY) array).length;
}

/* Builds a WEBAUTHN_CREDENTIAL list over ids (concatenated) split by lens.
 * The entries point into ids, which the caller owns. */
static WEBAUTHN_CREDENTIAL* cn1WaCredentials(BYTE* ids, DWORD idsLen, JAVA_OBJECT lens, DWORD* count) {
    int n = cn1WaIntLength(lens);
    int i;
    DWORD offset = 0;
    WEBAUTHN_CREDENTIAL* list;
    *count = 0;
    if (n <= 0 || ids == NULL) {
        return NULL;
    }
    list = (WEBAUTHN_CREDENTIAL*) calloc((size_t) n, sizeof(WEBAUTHN_CREDENTIAL));
    if (list == NULL) {
        return NULL;
    }
    for (i = 0; i < n; i++) {
        DWORD len = (DWORD) ((JAVA_ARRAY_INT*) CN1_ARRAY_DATA(lens))[i];
        if (offset + len > idsLen) {
            break;
        }
        list[i].dwVersion = WEBAUTHN_CREDENTIAL_CURRENT_VERSION;
        list[i].cbId = len;
        list[i].pbId = ids + offset;
        list[i].pwszCredentialType = WEBAUTHN_CREDENTIAL_TYPE_PUBLIC_KEY;
        offset += len;
        *count = (DWORD) (i + 1);
    }
    return list;
}

static JAVA_OBJECT cn1WaNewBytes(CODENAME_ONE_THREAD_STATE, int n) {
    return allocArray(threadStateData, n < 0 ? 0 : n, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
}

static void cn1WaSetOut(JAVA_OBJECT out, int index, JAVA_INT value) {
    if (out != JAVA_NULL && index < cn1WaIntLength(out)) {
        ((JAVA_ARRAY_INT*) CN1_ARRAY_DATA(out))[index] = value;
    }
}

JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_webauthnAvailable___R_boolean(CODENAME_ONE_THREAD_STATE) {
    return cn1WaLoad() ? JAVA_TRUE : JAVA_FALSE;
}

/* out: [0] HRESULT, [1] credential id length, [2] attestation object length,
 * [3] 1 platform, 2 cross-platform, 0 unknown, [4] authenticator data length.
 * Answers id || attestationObject || authenticatorData. */
JAVA_OBJECT com_codename1_impl_windows_WindowsNative_webauthnMakeCredential___java_lang_String_java_lang_String_byte_1ARRAY_java_lang_String_java_lang_String_byte_1ARRAY_int_1ARRAY_byte_1ARRAY_int_1ARRAY_int_int_int_int_int_int_1ARRAY_R_byte_1ARRAY(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT rpId, JAVA_OBJECT rpName, JAVA_OBJECT userId,
        JAVA_OBJECT userName, JAVA_OBJECT userDisplayName, JAVA_OBJECT clientData, JAVA_OBJECT algs,
        JAVA_OBJECT excludeIds, JAVA_OBJECT excludeLens, JAVA_INT attachment, JAVA_INT residentKey,
        JAVA_INT userVerification, JAVA_INT attestation, JAVA_INT timeoutMs, JAVA_OBJECT out) {
    WEBAUTHN_RP_ENTITY_INFORMATION rp;
    WEBAUTHN_USER_ENTITY_INFORMATION user;
    WEBAUTHN_COSE_CREDENTIAL_PARAMETER* params = NULL;
    WEBAUTHN_COSE_CREDENTIAL_PARAMETERS paramList;
    WEBAUTHN_CLIENT_DATA cd;
    WEBAUTHN_AUTHENTICATOR_MAKE_CREDENTIAL_OPTIONS opts;
    PWEBAUTHN_CREDENTIAL_ATTESTATION result = NULL;
    WEBAUTHN_CREDENTIAL* excluded = NULL;
    WCHAR* wRpId = NULL;
    WCHAR* wRpName = NULL;
    WCHAR* wUserName = NULL;
    WCHAR* wDisplayName = NULL;
    BYTE* idBytes = NULL;
    BYTE* cdBytes = NULL;
    BYTE* exBytes = NULL;
    DWORD idLen, cdLen, exLen, exCount = 0;
    int algCount, i;
    HRESULT hr;
    JAVA_OBJECT answer = JAVA_NULL;

    if (!cn1WaLoad()) {
        cn1WaSetOut(out, 0, (JAVA_INT) E_NOTIMPL);
        return JAVA_NULL;
    }
    wRpId = cn1WinJavaStringToWide(threadStateData, rpId, NULL);
    wRpName = cn1WinJavaStringToWide(threadStateData, rpName, NULL);
    wUserName = cn1WinJavaStringToWide(threadStateData, userName, NULL);
    wDisplayName = cn1WinJavaStringToWide(threadStateData, userDisplayName, NULL);
    idBytes = cn1WaCopyBytes(userId, &idLen);
    cdBytes = cn1WaCopyBytes(clientData, &cdLen);
    exBytes = cn1WaCopyBytes(excludeIds, &exLen);
    excluded = cn1WaCredentials(exBytes, exLen, excludeLens, &exCount);
    algCount = cn1WaIntLength(algs);
    if (algCount > 0) {
        params = (WEBAUTHN_COSE_CREDENTIAL_PARAMETER*) calloc((size_t) algCount, sizeof(WEBAUTHN_COSE_CREDENTIAL_PARAMETER));
    }
    if (wRpId == NULL || idBytes == NULL || cdBytes == NULL || params == NULL) {
        hr = E_INVALIDARG;
        goto done;
    }
    for (i = 0; i < algCount; i++) {
        params[i].dwVersion = WEBAUTHN_COSE_CREDENTIAL_PARAMETER_CURRENT_VERSION;
        params[i].pwszCredentialType = WEBAUTHN_CREDENTIAL_TYPE_PUBLIC_KEY;
        params[i].lAlg = (LONG) ((JAVA_ARRAY_INT*) CN1_ARRAY_DATA(algs))[i];
    }
    paramList.cCredentialParameters = (DWORD) algCount;
    paramList.pCredentialParameters = params;

    memset(&rp, 0, sizeof(rp));
    rp.dwVersion = WEBAUTHN_RP_ENTITY_INFORMATION_CURRENT_VERSION; /* 1 in every SDK */
    rp.pwszId = wRpId;
    rp.pwszName = wRpName != NULL ? wRpName : wRpId;

    memset(&user, 0, sizeof(user));
    user.dwVersion = WEBAUTHN_USER_ENTITY_INFORMATION_CURRENT_VERSION;
    user.cbId = idLen;
    user.pbId = idBytes;
    user.pwszName = wUserName != NULL ? wUserName : L"";
    user.pwszDisplayName = wDisplayName != NULL ? wDisplayName : user.pwszName;

    memset(&cd, 0, sizeof(cd));
    cd.dwVersion = WEBAUTHN_CLIENT_DATA_CURRENT_VERSION;
    cd.cbClientDataJSON = cdLen;
    cd.pbClientDataJSON = cdBytes;
    cd.pwszHashAlgId = WEBAUTHN_HASH_ALGORITHM_SHA_256;

    memset(&opts, 0, sizeof(opts));
    /* API 1 and 2 know options v3; API 3 (Windows 11) added v4's
     * bPreferResidentKey. "preferred" without it is asked as "required" by
     * the Java side, which is what a passkey wants. */
    opts.dwVersion = cn1WaApiVersion >= 3 ? WEBAUTHN_AUTHENTICATOR_MAKE_CREDENTIAL_OPTIONS_VERSION_4
            : WEBAUTHN_AUTHENTICATOR_MAKE_CREDENTIAL_OPTIONS_VERSION_3;
    opts.dwTimeoutMilliseconds = timeoutMs > 0 ? (DWORD) timeoutMs : 60000;
    opts.CredentialList.cCredentials = exCount;
    opts.CredentialList.pCredentials = excluded;
    opts.dwAuthenticatorAttachment = (DWORD) attachment;
    opts.bRequireResidentKey = residentKey == 2 ? TRUE : FALSE;
    if (residentKey == 1) {
        if (cn1WaApiVersion >= 3) {
            opts.bPreferResidentKey = TRUE;
        } else {
            opts.bRequireResidentKey = TRUE;
        }
    }
    opts.dwUserVerificationRequirement = (DWORD) userVerification;
    opts.dwAttestationConveyancePreference = (DWORD) attestation;

    CN1_YIELD_THREAD;
    hr = cn1WaMake(cn1WaHwnd(), &rp, &user, &paramList, &cd, &opts, &result);
    CN1_RESUME_THREAD;

done:
    cn1WaSetOut(out, 0, (JAVA_INT) hr);
    if (SUCCEEDED(hr) && result != NULL) {
        int total = (int) (result->cbCredentialId + result->cbAttestationObject
                + result->cbAuthenticatorData);
        int kind = 0;
        if (result->dwVersion >= WEBAUTHN_CREDENTIAL_ATTESTATION_VERSION_3) {
            kind = result->dwUsedTransport == WEBAUTHN_CTAP_TRANSPORT_INTERNAL ? 1
                    : (result->dwUsedTransport != 0 ? 2 : 0);
        }
        answer = cn1WaNewBytes(threadStateData, total);
        if (answer != JAVA_NULL) {
            BYTE* dst = (BYTE*) CN1_ARRAY_DATA(answer);
            memcpy(dst, result->pbCredentialId, result->cbCredentialId);
            memcpy(dst + result->cbCredentialId, result->pbAttestationObject, result->cbAttestationObject);
            if (result->cbAuthenticatorData > 0) {
                memcpy(dst + result->cbCredentialId + result->cbAttestationObject,
                        result->pbAuthenticatorData, result->cbAuthenticatorData);
            }
        }
        cn1WaSetOut(out, 1, (JAVA_INT) result->cbCredentialId);
        cn1WaSetOut(out, 2, (JAVA_INT) result->cbAttestationObject);
        cn1WaSetOut(out, 3, kind);
        cn1WaSetOut(out, 4, (JAVA_INT) result->cbAuthenticatorData);
    }
    if (result != NULL) {
        cn1WaFreeAtt(result);
    }
    free(params);
    free(excluded);
    free(exBytes);
    free(cdBytes);
    free(idBytes);
    free(wDisplayName);
    free(wUserName);
    free(wRpName);
    free(wRpId);
    return answer;
}

/* out: [0] HRESULT, [1] credential id length, [2] authenticator data length,
 * [3] signature length, [4] user handle length.
 * Answers id || authenticatorData || signature || userHandle. */
JAVA_OBJECT com_codename1_impl_windows_WindowsNative_webauthnGetAssertion___java_lang_String_byte_1ARRAY_byte_1ARRAY_int_1ARRAY_int_int_int_1ARRAY_R_byte_1ARRAY(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT rpId, JAVA_OBJECT clientData, JAVA_OBJECT allowIds,
        JAVA_OBJECT allowLens, JAVA_INT userVerification, JAVA_INT timeoutMs, JAVA_OBJECT out) {
    WEBAUTHN_CLIENT_DATA cd;
    WEBAUTHN_AUTHENTICATOR_GET_ASSERTION_OPTIONS opts;
    PWEBAUTHN_ASSERTION result = NULL;
    WEBAUTHN_CREDENTIAL* allowed = NULL;
    WCHAR* wRpId = NULL;
    BYTE* cdBytes = NULL;
    BYTE* alBytes = NULL;
    DWORD cdLen, alLen, alCount = 0;
    HRESULT hr;
    JAVA_OBJECT answer = JAVA_NULL;

    if (!cn1WaLoad()) {
        cn1WaSetOut(out, 0, (JAVA_INT) E_NOTIMPL);
        return JAVA_NULL;
    }
    wRpId = cn1WinJavaStringToWide(threadStateData, rpId, NULL);
    cdBytes = cn1WaCopyBytes(clientData, &cdLen);
    alBytes = cn1WaCopyBytes(allowIds, &alLen);
    allowed = cn1WaCredentials(alBytes, alLen, allowLens, &alCount);
    if (wRpId == NULL || cdBytes == NULL) {
        hr = E_INVALIDARG;
        goto done;
    }
    memset(&cd, 0, sizeof(cd));
    cd.dwVersion = WEBAUTHN_CLIENT_DATA_CURRENT_VERSION;
    cd.cbClientDataJSON = cdLen;
    cd.pbClientDataJSON = cdBytes;
    cd.pwszHashAlgId = WEBAUTHN_HASH_ALGORITHM_SHA_256;

    memset(&opts, 0, sizeof(opts));
    /* v4 is what API version 1 (Windows 10 1903) shipped. */
    opts.dwVersion = WEBAUTHN_AUTHENTICATOR_GET_ASSERTION_OPTIONS_VERSION_4;
    opts.dwTimeoutMilliseconds = timeoutMs > 0 ? (DWORD) timeoutMs : 60000;
    opts.CredentialList.cCredentials = alCount;
    opts.CredentialList.pCredentials = allowed;
    opts.dwAuthenticatorAttachment = WEBAUTHN_AUTHENTICATOR_ATTACHMENT_ANY;
    opts.dwUserVerificationRequirement = (DWORD) userVerification;

    CN1_YIELD_THREAD;
    hr = cn1WaGet(cn1WaHwnd(), wRpId, &cd, &opts, &result);
    CN1_RESUME_THREAD;

done:
    cn1WaSetOut(out, 0, (JAVA_INT) hr);
    if (SUCCEEDED(hr) && result != NULL) {
        DWORD idLen = result->Credential.cbId;
        int total = (int) (idLen + result->cbAuthenticatorData + result->cbSignature + result->cbUserId);
        answer = cn1WaNewBytes(threadStateData, total);
        if (answer != JAVA_NULL) {
            BYTE* dst = (BYTE*) CN1_ARRAY_DATA(answer);
            memcpy(dst, result->Credential.pbId, idLen);
            dst += idLen;
            memcpy(dst, result->pbAuthenticatorData, result->cbAuthenticatorData);
            dst += result->cbAuthenticatorData;
            memcpy(dst, result->pbSignature, result->cbSignature);
            dst += result->cbSignature;
            if (result->cbUserId > 0) {
                memcpy(dst, result->pbUserId, result->cbUserId);
            }
        }
        cn1WaSetOut(out, 1, (JAVA_INT) idLen);
        cn1WaSetOut(out, 2, (JAVA_INT) result->cbAuthenticatorData);
        cn1WaSetOut(out, 3, (JAVA_INT) result->cbSignature);
        cn1WaSetOut(out, 4, (JAVA_INT) result->cbUserId);
    }
    if (result != NULL) {
        cn1WaFreeAsn(result);
    }
    free(allowed);
    free(alBytes);
    free(cdBytes);
    free(wRpId);
    return answer;
}

#endif /* _WIN32 && !CN1_WINDOWS_UWP */
