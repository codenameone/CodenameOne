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
package com.codename1.impl.javase;

import com.codename1.io.JSONParser;
import com.codename1.io.Storage;
import com.codename1.io.webauthn.WebAuthnClient;
import com.codename1.io.webauthn.WebAuthnException;
import com.codename1.io.webauthn.WebAuthnNative;
import com.codename1.ui.Display;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A software passkey authenticator for the **simulator only**, so a sign-in flow built on
/// `WebAuthnClient` can be exercised end to end against a real relying-party server without a
/// device.
///
/// It is a test double, not a credential store: the private keys are kept in the simulated
/// application's storage in the clear, attestation is `none`, and user verification is a dialog
/// that asks the developer to approve. It is therefore never active in a desktop build, where
/// [#isSupported()] answers false -- a desktop JVM has no platform passkey API to call.
///
/// The client data names the origin `https://<rpId>` unless the display property
/// `webauthn.simulatorOrigin` says otherwise; a relying party accepts the simulator's
/// assertions only when it lists that origin, as it would a browser's.
final class JavaSESimulatorPasskeys implements WebAuthnNative {
    private static final String STORE = "CN1SimulatorPasskeys";
    private static final SecureRandom RANDOM = new SecureRandom();

    /// Guards every read-modify-write of the stored list. Ceremonies overlap and the approval
    /// dialog waits for the developer, so a ceremony re-reads the list under this lock after
    /// approval rather than writing back the copy it read before: a stale copy would drop a
    /// passkey another ceremony enrolled meanwhile.
    private static final Object STORE_LOCK = new Object();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private JavaSESimulatorPasskeys() {
    }

    /// Registers the authenticator with `WebAuthnClient`; called from `JavaSEPort.init`.
    static void install() {
        WebAuthnClient.setProvider(new JavaSESimulatorPasskeys());
    }

    @Override
    public boolean isSupported() {
        JavaSEPort port = JavaSEPort.instance;
        return port != null && port.isSimulator();
    }

    @Override
    public String createPasskey(String creationOptionsJson) throws WebAuthnException {
        Map<String, Object> options = unwrap(parse(creationOptionsJson));
        Map<String, Object> rp = map(options.get("rp"));
        Map<String, Object> user = map(options.get("user"));
        String rpId = string(rp.get("id"));
        String challenge = string(options.get("challenge"));
        if (rpId == null || challenge == null || user.get("id") == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "rp.id, user.id and challenge are required");
        }
        if (!algorithmAllowed(options.get("pubKeyCredParams"))) {
            throw new WebAuthnException(WebAuthnException.NOT_SUPPORTED,
                    "The simulator authenticator only supports ES256 (-7)");
        }
        String userName = string(user.get("name"));
        List<Map<String, Object>> stored = load();
        for (Object ex : list(options.get("excludeCredentials"))) {
            String id = string(map(ex).get("id"));
            for (Map<String, Object> c : stored) {
                if (id != null && id.equals(c.get("id")) && rpId.equals(c.get("rpId"))) {
                    throw new WebAuthnException(WebAuthnException.INVALID_STATE,
                            "A passkey for this account already exists on this authenticator");
                }
            }
        }
        if (!approve("Create a passkey for \"" + userName + "\" on " + rpId + "?\n\n"
                + "This is the Codename One simulator's test authenticator; the key is stored "
                + "unprotected in the app's simulated storage.")) {
            return null;
        }
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            KeyPair kp = g.generateKeyPair();
            byte[] credId = new byte[16];
            RANDOM.nextBytes(credId);
            String id = B64.encodeToString(credId);
            ECPublicKey pub = (ECPublicKey) kp.getPublic();

            byte[] clientData = clientData("webauthn.create", challenge, rpId);
            ByteArrayOutputStream attested = new ByteArrayOutputStream();
            attested.write(new byte[16]); // AAGUID: all zero, a software authenticator
            attested.write((credId.length >> 8) & 0xff);
            attested.write(credId.length & 0xff);
            attested.write(credId);
            attested.write(coseKey(pub));
            byte[] authData = authenticatorData(rpId, 0x45, 0, attested.toByteArray());

            Cbor att = new Cbor();
            att.mapHeader(3);
            att.text("fmt");
            att.text("none");
            att.text("attStmt");
            att.mapHeader(0);
            att.text("authData");
            att.bytes(authData);

            Map<String, Object> rec = new LinkedHashMap<String, Object>();
            rec.put("id", id);
            rec.put("rpId", rpId);
            rec.put("userId", string(user.get("id")));
            rec.put("userName", userName);
            rec.put("key", B64.encodeToString(kp.getPrivate().getEncoded()));
            rec.put("counter", "0");
            synchronized (STORE_LOCK) {
                List<Map<String, Object>> current = load();
                current.add(rec);
                save(current);
            }

            StringBuilder sb = new StringBuilder();
            sb.append("{\"id\":").append(q(id)).append(",\"rawId\":").append(q(id))
                    .append(",\"type\":\"public-key\",\"authenticatorAttachment\":\"platform\"")
                    .append(",\"clientExtensionResults\":{},\"response\":{")
                    .append("\"clientDataJSON\":").append(q(B64.encodeToString(clientData)))
                    .append(",\"attestationObject\":").append(q(B64.encodeToString(att.toByteArray())))
                    .append(",\"authenticatorData\":").append(q(B64.encodeToString(authData)))
                    .append(",\"publicKey\":").append(q(B64.encodeToString(pub.getEncoded())))
                    .append(",\"publicKeyAlgorithm\":-7,\"transports\":[\"internal\"]}}");
            return sb.toString();
        } catch (GeneralSecurityException | IOException e) {
            throw new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                    "Simulator passkey creation failed: " + e.getMessage(), e);
        }
    }

    @Override
    public String getPasskey(String requestOptionsJson) throws WebAuthnException {
        Map<String, Object> options = unwrap(parse(requestOptionsJson));
        String rpId = string(options.get("rpId"));
        String challenge = string(options.get("challenge"));
        if (rpId == null || challenge == null) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS,
                    "rpId and challenge are required");
        }
        List<String> allowed = new ArrayList<String>();
        for (Object a : list(options.get("allowCredentials"))) {
            String id = string(map(a).get("id"));
            if (id != null) {
                allowed.add(id);
            }
        }
        List<Map<String, Object>> stored = load();
        List<Map<String, Object>> candidates = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> c : stored) {
            if (rpId.equals(c.get("rpId")) && (allowed.isEmpty() || allowed.contains(c.get("id")))) {
                candidates.add(c);
            }
        }
        if (candidates.isEmpty()) {
            approve("No simulator passkey for " + rpId + " matches this request.");
            return null;
        }
        Map<String, Object> chosen = choose(rpId, candidates);
        if (chosen == null) {
            return null;
        }
        try {
            int counter;
            synchronized (STORE_LOCK) {
                List<Map<String, Object>> current = load();
                Map<String, Object> rec = null;
                for (Map<String, Object> c : current) {
                    if (String.valueOf(chosen.get("id")).equals(c.get("id"))
                            && rpId.equals(c.get("rpId"))) {
                        rec = c;
                        break;
                    }
                }
                if (rec == null) {
                    // removed while the developer was choosing
                    return null;
                }
                counter = Integer.parseInt(String.valueOf(rec.get("counter"))) + 1;
                rec.put("counter", String.valueOf(counter));
                save(current);
            }
            byte[] clientData = clientData("webauthn.get", challenge, rpId);
            byte[] authData = authenticatorData(rpId, 0x05, counter, null);
            PrivateKey key = KeyFactory.getInstance("EC").generatePrivate(
                    new PKCS8EncodedKeySpec(B64D.decode(String.valueOf(chosen.get("key")))));
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(key);
            sig.update(authData);
            sig.update(MessageDigest.getInstance("SHA-256").digest(clientData));
            String id = String.valueOf(chosen.get("id"));
            StringBuilder sb = new StringBuilder();
            sb.append("{\"id\":").append(q(id)).append(",\"rawId\":").append(q(id))
                    .append(",\"type\":\"public-key\",\"authenticatorAttachment\":\"platform\"")
                    .append(",\"clientExtensionResults\":{},\"response\":{")
                    .append("\"clientDataJSON\":").append(q(B64.encodeToString(clientData)))
                    .append(",\"authenticatorData\":").append(q(B64.encodeToString(authData)))
                    .append(",\"signature\":").append(q(B64.encodeToString(sig.sign())))
                    .append(",\"userHandle\":").append(q(String.valueOf(chosen.get("userId"))))
                    .append("}}");
            return sb.toString();
        } catch (GeneralSecurityException e) {
            throw new WebAuthnException(WebAuthnException.TRANSPORT_ERROR,
                    "Simulator passkey sign-in failed: " + e.getMessage(), e);
        }
    }

    // ---- WebAuthn encodings ----

    static byte[] clientData(String type, String challenge, String rpId) {
        String origin = Display.isInitialized()
                ? Display.getInstance().getProperty("webauthn.simulatorOrigin", "https://" + rpId)
                : "https://" + rpId;
        // Written as base64url whatever alphabet the options used, as a browser does.
        String c = challenge.replace('+', '-').replace('/', '_');
        while (c.endsWith("=")) {
            c = c.substring(0, c.length() - 1);
        }
        String json = "{\"type\":" + q(type) + ",\"challenge\":" + q(c)
                + ",\"origin\":" + q(origin) + ",\"crossOrigin\":false}";
        return json.getBytes(StandardCharsets.UTF_8);
    }

    static byte[] authenticatorData(String rpId, int flags, int counter, byte[] attested)
            throws GeneralSecurityException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] rpHash = MessageDigest.getInstance("SHA-256").digest(rpId.getBytes(StandardCharsets.UTF_8));
        out.write(rpHash, 0, rpHash.length);
        out.write(flags);
        out.write((counter >>> 24) & 0xff);
        out.write((counter >>> 16) & 0xff);
        out.write((counter >>> 8) & 0xff);
        out.write(counter & 0xff);
        if (attested != null) {
            out.write(attested, 0, attested.length);
        }
        return out.toByteArray();
    }

    /// The COSE_Key of an ES256 public key: {1: 2, 3: -7, -1: 1, -2: x, -3: y}.
    static byte[] coseKey(ECPublicKey pub) {
        Cbor c = new Cbor();
        c.mapHeader(5);
        c.integer(1);
        c.integer(2);
        c.integer(3);
        c.integer(-7);
        c.integer(-1);
        c.integer(1);
        c.integer(-2);
        c.bytes(fixed32(pub.getW().getAffineX()));
        c.integer(-3);
        c.bytes(fixed32(pub.getW().getAffineY()));
        return c.toByteArray();
    }

    private static byte[] fixed32(BigInteger v) {
        byte[] raw = v.toByteArray();
        byte[] out = new byte[32];
        int copy = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - copy, out, 32 - copy, copy);
        return out;
    }

    /// The few CBOR shapes an attestation object and a COSE key need.
    static final class Cbor {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        private void head(int major, long value) {
            int mt = major << 5;
            if (value < 24) {
                out.write(mt | (int) value);
            } else if (value < 0x100) {
                out.write(mt | 24);
                out.write((int) value);
            } else if (value < 0x10000) {
                out.write(mt | 25);
                out.write((int) (value >> 8) & 0xff);
                out.write((int) value & 0xff);
            } else {
                out.write(mt | 26);
                out.write((int) (value >> 24) & 0xff);
                out.write((int) (value >> 16) & 0xff);
                out.write((int) (value >> 8) & 0xff);
                out.write((int) value & 0xff);
            }
        }

        void integer(long v) {
            if (v >= 0) {
                head(0, v);
            } else {
                head(1, -1 - v);
            }
        }

        void bytes(byte[] b) {
            head(2, b.length);
            out.write(b, 0, b.length);
        }

        void text(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            head(3, b.length);
            out.write(b, 0, b.length);
        }

        void mapHeader(int n) {
            head(5, n);
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    // ---- storage and UI ----

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> load() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Object raw = Storage.getInstance().readObject(STORE);
        if (raw instanceof String) {
            try {
                Map<String, Object> root = new JSONParser().parseJSON(new StringReader((String) raw));
                for (Object o : list(root.get("root"))) {
                    if (o instanceof Map) {
                        out.add((Map<String, Object>) o);
                    }
                }
            } catch (IOException e) {
                com.codename1.io.Log.e(e);
            }
        }
        return out;
    }

    private static void save(List<Map<String, Object>> creds) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < creds.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> e : creds.get(i).entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(q(e.getKey())).append(':').append(q(String.valueOf(e.getValue())));
            }
            sb.append('}');
        }
        sb.append(']');
        Storage.getInstance().writeObject(STORE, sb.toString());
    }

    private static boolean approve(final String message) {
        final boolean[] ok = new boolean[1];
        runOnSwing(new Runnable() {
            @Override
            public void run() {
                ok[0] = javax.swing.JOptionPane.showConfirmDialog(null, message,
                        "Simulator passkey", javax.swing.JOptionPane.OK_CANCEL_OPTION)
                        == javax.swing.JOptionPane.OK_OPTION;
            }
        });
        return ok[0];
    }

    private static Map<String, Object> choose(String rpId, final List<Map<String, Object>> candidates) {
        final String[] names = new String[candidates.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = String.valueOf(candidates.get(i).get("userName"));
        }
        final String message = "Sign in to " + rpId + " with a simulator passkey:";
        final Object[] picked = new Object[1];
        runOnSwing(new Runnable() {
            @Override
            public void run() {
                picked[0] = javax.swing.JOptionPane.showInputDialog(null, message, "Simulator passkey",
                        javax.swing.JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
            }
        });
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(picked[0])) {
                return candidates.get(i);
            }
        }
        return null;
    }

    private static void runOnSwing(Runnable r) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            r.run();
            return;
        }
        try {
            javax.swing.SwingUtilities.invokeAndWait(r);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException e) {
            com.codename1.io.Log.e(e);
        }
    }

    // ---- JSON helpers ----

    private static Map<String, Object> parse(String json) throws WebAuthnException {
        try {
            return new JSONParser().parseJSON(new StringReader(json));
        } catch (IOException e) {
            throw new WebAuthnException(WebAuthnException.INVALID_OPTIONS, "Malformed options JSON");
        }
    }

    private static Map<String, Object> unwrap(Map<String, Object> m) {
        Object pk = m.get("publicKey");
        return pk instanceof Map ? map(pk) : m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<String, Object>();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object o) {
        return o instanceof List ? (List<Object>) o : new ArrayList<Object>();
    }

    private static String string(Object o) {
        return o == null ? null : o.toString();
    }

    private static boolean algorithmAllowed(Object params) {
        List<Object> l = list(params);
        if (l.isEmpty()) {
            return true;
        }
        for (Object p : l) {
            Object alg = map(p).get("alg");
            if (alg instanceof Number && ((Number) alg).intValue() == -7) {
                return true;
            }
        }
        return false;
    }

    static String q(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
