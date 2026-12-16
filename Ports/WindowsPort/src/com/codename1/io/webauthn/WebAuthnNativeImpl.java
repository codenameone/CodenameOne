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
package com.codename1.io.webauthn;

import com.codename1.impl.windows.WindowsNative;
import com.codename1.io.JSONParser;
import com.codename1.ui.Display;
import com.codename1.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/// Passkeys on the native Windows port, over `webauthn.dll`
/// (`cn1_windows_webauthn.c`).
///
/// The JSON half lives here and the C half only moves bytes: the options are
/// parsed into flat arrays, and the response JSON is built from the raw
/// outputs. Windows takes the client data from the caller instead of building
/// it, so this class writes `clientDataJSON` once and hands the authenticator
/// and the relying party the same bytes.
///
/// The origin in the client data is `https://<rpId>`, or the Display property
/// `webauthn.windowsOrigin` when set. Windows has no passkey autofill API, so
/// this provider does not implement [WebAuthnConditionalNative].
public class WebAuthnNativeImpl implements WebAuthnNative {
    private static final int NTE_USER_CANCELLED = 0x80090036;
    private static final int NTE_EXISTS = 0x8009000F;
    private static final int NTE_NOT_FOUND = 0x80090011;
    private static final int NTE_INVALID_PARAMETER = 0x80090027;
    private static final int NTE_DEVICE_NOT_FOUND = 0x80090035;
    private static final int NTE_NOT_SUPPORTED = 0x80090029;
    private static final int ERROR_TIMEOUT_HR = 0x800705B4;
    private static final int ERROR_CANCELLED_HR = 0x800704C7;

    /// Registers this provider with [WebAuthnClient]; called from the port's init.
    public static void init() {
        WebAuthnClient.setProvider(new WebAuthnNativeImpl());
    }

    @Override
    public boolean isSupported() {
        return WindowsNative.webauthnAvailable();
    }

    @Override
    public String createPasskey(String creationOptionsJson) throws WebAuthnException {
        Map<String, Object> o = parse(creationOptionsJson);
        Map<String, Object> rp = map(o.get("rp"));
        Map<String, Object> user = map(o.get("user"));
        String rpId = rp == null ? null : str(rp.get("id"));
        String rpName = rp == null ? null : str(rp.get("name"));
        String origin = origin(rpId);
        if (rpId == null) {
            rpId = hostOf(origin);
        }
        if (rpName == null) {
            rpName = rpId;
        }
        String challenge = str(o.get("challenge"));
        byte[] userId = user == null ? null : bytes(user.get("id"));
        if (challenge == null || userId == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "challenge and user.id are required");
        }
        int[] algs = algorithms(list(o.get("pubKeyCredParams")));
        ByteArrayOutputStream ids = new ByteArrayOutputStream();
        int[] lens = credentialIds(list(o.get("excludeCredentials")), ids);

        int attachment = 0;
        int residentKey = 0;
        int uv = 2;
        Map<String, Object> sel = map(o.get("authenticatorSelection"));
        if (sel != null) {
            String a = str(sel.get("authenticatorAttachment"));
            if ("platform".equals(a)) {
                attachment = 1;
            } else if ("cross-platform".equals(a)) {
                attachment = 2;
            }
            String rk = str(sel.get("residentKey"));
            Object req = sel.get("requireResidentKey");
            if ("required".equals(rk) || (rk == null && Boolean.TRUE.equals(req) || "true".equals(req))) {
                residentKey = 2;
            } else if ("preferred".equals(rk)) {
                residentKey = 1;
            }
            uv = userVerification(str(sel.get("userVerification")));
        }
        String att = str(o.get("attestation"));
        int attestation = "direct".equals(att) || "enterprise".equals(att) ? 3
                : "indirect".equals(att) ? 2 : 1;

        byte[] clientData = clientData("webauthn.create", challenge, origin);
        int[] out = new int[5];
        byte[] r = WindowsNative.webauthnMakeCredential(rpId, rpName, userId,
                user == null ? null : str(user.get("name")),
                user == null ? null : str(user.get("displayName")),
                clientData, algs, ids.toByteArray(), lens, attachment, residentKey, uv,
                attestation, timeout(o), out);
        if (r == null) {
            return fail(out[0]);
        }
        byte[] id = slice(r, 0, out[1]);
        byte[] attObj = slice(r, out[1], out[2]);
        byte[] authData = slice(r, out[1] + out[2], out[4]);
        String rawId = Base64.encodeUrlSafe(id);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":\"").append(rawId).append("\",\"rawId\":\"").append(rawId)
                .append("\",\"type\":\"public-key\",\"response\":{\"clientDataJSON\":\"")
                .append(Base64.encodeUrlSafe(clientData))
                .append("\",\"attestationObject\":\"").append(Base64.encodeUrlSafe(attObj))
                .append(authData.length > 0 ? "\",\"authenticatorData\":\"" + Base64.encodeUrlSafe(authData) : "")
                .append("\",\"transports\":[").append(out[3] == 1 ? "\"internal\"" : "")
                .append("]}");
        appendAttachment(sb, out[3]);
        sb.append(",\"clientExtensionResults\":{}}");
        return sb.toString();
    }

    @Override
    public String getPasskey(String requestOptionsJson) throws WebAuthnException {
        Map<String, Object> o = parse(requestOptionsJson);
        String rpId = str(o.get("rpId"));
        String origin = origin(rpId);
        if (rpId == null) {
            rpId = hostOf(origin);
        }
        String challenge = str(o.get("challenge"));
        if (challenge == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS, "challenge is required");
        }
        ByteArrayOutputStream ids = new ByteArrayOutputStream();
        int[] lens = credentialIds(list(o.get("allowCredentials")), ids);
        byte[] clientData = clientData("webauthn.get", challenge, origin);
        int[] out = new int[5];
        byte[] r = WindowsNative.webauthnGetAssertion(rpId, clientData, ids.toByteArray(), lens,
                userVerification(str(o.get("userVerification"))), timeout(o), out);
        if (r == null) {
            return fail(out[0]);
        }
        int off = 0;
        byte[] id = slice(r, off, out[1]);
        off += out[1];
        byte[] authData = slice(r, off, out[2]);
        off += out[2];
        byte[] sig = slice(r, off, out[3]);
        off += out[3];
        byte[] userHandle = slice(r, off, out[4]);
        String rawId = Base64.encodeUrlSafe(id);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":\"").append(rawId).append("\",\"rawId\":\"").append(rawId)
                .append("\",\"type\":\"public-key\",\"response\":{\"clientDataJSON\":\"")
                .append(Base64.encodeUrlSafe(clientData))
                .append("\",\"authenticatorData\":\"").append(Base64.encodeUrlSafe(authData))
                .append("\",\"signature\":\"").append(Base64.encodeUrlSafe(sig)).append('"');
        if (userHandle.length > 0) {
            sb.append(",\"userHandle\":\"").append(Base64.encodeUrlSafe(userHandle)).append('"');
        }
        sb.append('}');
        sb.append(",\"clientExtensionResults\":{}}");
        return sb.toString();
    }

    /// Null for a dismissed sheet, which WebAuthnClient reports as NotAllowed;
    /// an exception named after the DOM error for anything else.
    private static String fail(int hr) throws WebAuthnException {
        if (hr == NTE_USER_CANCELLED || hr == ERROR_CANCELLED_HR) {
            return null;
        }
        String hex = "0x" + Integer.toHexString(hr);
        if (hr == NTE_EXISTS) {
            throw new WebAuthnException(WebAuthnException.INVALID_STATE,
                    "A passkey for this account already exists on the authenticator (" + hex + ")");
        }
        if (hr == NTE_NOT_FOUND || hr == ERROR_TIMEOUT_HR) {
            throw new WebAuthnException(WebAuthnException.NOT_ALLOWED,
                    "No matching passkey, or the request timed out (" + hex + ")");
        }
        if (hr == NTE_DEVICE_NOT_FOUND || hr == NTE_NOT_SUPPORTED || hr == 0x80004001) {
            throw new WebAuthnException(WebAuthnException.NOT_SUPPORTED,
                    "No authenticator supports this request (" + hex + ")");
        }
        if (hr == NTE_INVALID_PARAMETER || hr == 0x80070057) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "Windows rejected the options (" + hex + ")");
        }
        throw new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                "webauthn.dll failed with HRESULT " + hex);
    }

    private static void appendAttachment(StringBuilder sb, int kind) {
        if (kind == 1) {
            sb.append(",\"authenticatorAttachment\":\"platform\"");
        } else if (kind == 2) {
            sb.append(",\"authenticatorAttachment\":\"cross-platform\"");
        }
    }

    private static String origin(String rpId) throws WebAuthnException {
        String o = Display.getInstance().getProperty("webauthn.windowsOrigin", null);
        if (o != null && o.length() > 0) {
            while (o.endsWith("/")) {
                o = o.substring(0, o.length() - 1);
            }
            return o;
        }
        if (rpId == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "rp id is required on Windows unless webauthn.windowsOrigin is set");
        }
        return "https://" + rpId;
    }

    /// The host of an origin, the rp id a browser would default to.
    private static String hostOf(String origin) {
        int start = origin.indexOf("://");
        start = start < 0 ? 0 : start + 3;
        int end = origin.length();
        int colon = origin.indexOf(':', start);
        if (colon > 0) {
            end = colon;
        }
        int slash = origin.indexOf('/', start);
        if (slash > 0 && slash < end) {
            end = slash;
        }
        return origin.substring(start, end);
    }

    /// The exact bytes the authenticator hashes and the server verifies.
    private static byte[] clientData(String type, String challenge, String origin) {
        // The relying party compares against base64url, which is what a browser writes whatever
        // alphabet the options used.
        String c = challenge.replace('+', '-').replace('/', '_');
        while (c.endsWith("=")) {
            c = c.substring(0, c.length() - 1);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"").append(type).append("\",\"challenge\":\"").append(c)
                .append("\",\"origin\":\"");
        for (int i = 0; i < origin.length(); i++) {
            char ch = origin.charAt(i);
            if (ch == '"' || ch == '\\') {
                sb.append('\\');
            }
            sb.append(ch);
        }
        sb.append("\",\"crossOrigin\":false}");
        try {
            return sb.toString().getBytes("UTF-8");
        } catch (IOException e) {
            return sb.toString().getBytes();
        }
    }

    private static int userVerification(String uv) {
        if ("required".equals(uv)) {
            return 1;
        }
        if ("discouraged".equals(uv)) {
            return 3;
        }
        return 2;
    }

    private static int timeout(Map<String, Object> o) {
        Object t = o.get("timeout");
        return t instanceof Number ? ((Number) t).intValue() : 0;
    }

    private static int[] algorithms(List<Object> params) {
        int count = 0;
        int[] tmp = new int[params == null ? 0 : params.size()];
        if (params != null) {
            for (Object p : params) {
                Map<String, Object> m = map(p);
                Object alg = m == null ? null : m.get("alg");
                if (alg instanceof Number) {
                    tmp[count++] = ((Number) alg).intValue();
                }
            }
        }
        if (count == 0) {
            return new int[] {-7, -257};
        }
        int[] out = new int[count];
        System.arraycopy(tmp, 0, out, 0, count);
        return out;
    }

    private static int[] credentialIds(List<Object> creds, ByteArrayOutputStream ids) {
        int count = 0;
        int[] tmp = new int[creds == null ? 0 : creds.size()];
        if (creds != null) {
            for (Object c : creds) {
                Map<String, Object> m = map(c);
                byte[] id = m == null ? null : bytes(m.get("id"));
                if (id != null && id.length > 0) {
                    ids.write(id, 0, id.length);
                    tmp[count++] = id.length;
                }
            }
        }
        int[] out = new int[count];
        System.arraycopy(tmp, 0, out, 0, count);
        return out;
    }

    private static byte[] slice(byte[] src, int off, int len) {
        int n = len < 0 ? 0 : Math.min(len, Math.max(0, src.length - off));
        byte[] b = new byte[n];
        if (n > 0) {
            System.arraycopy(src, off, b, 0, n);
        }
        return b;
    }

    private static Map<String, Object> parse(String json) throws WebAuthnException {
        try {
            Map<String, Object> m = json == null ? null : JSONParser.parseJSON(json);
            if (m == null) {
                throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS, "Options JSON is empty");
            }
            // WebAuthnClient may hand over the bare options or a wrapper with "publicKey".
            Map<String, Object> pk = map(m.get("publicKey"));
            return pk != null ? pk : m;
        } catch (IOException e) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "Invalid options JSON: " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return o instanceof List ? (List<Object>) o : null;
    }

    private static String str(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private static byte[] bytes(Object o) {
        return o instanceof String ? Base64.decodeUrlSafe((String) o) : null;
    }
}
