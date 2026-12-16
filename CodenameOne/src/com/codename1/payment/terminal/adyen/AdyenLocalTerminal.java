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
package com.codename1.payment.terminal.adyen;

import com.codename1.io.JSONParser;
import com.codename1.payment.terminal.HttpTerminalTransport;
import com.codename1.payment.terminal.TerminalTransport;
import com.codename1.security.Aes;
import com.codename1.security.Hash;
import com.codename1.security.Hmac;
import com.codename1.security.Pbkdf2;
import com.codename1.security.SecureRandom;
import com.codename1.util.Base64;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.Map;
import com.codename1.io.JSONWriter;

/// Any Adyen payment terminal, reached directly over the shop's network
/// with Adyen's local Terminal API -- no internet round trip, so a sale
/// keeps working when the till's connection to Adyen is slow.
///
/// It speaks the same messages as [AdyenCloudTerminal] and does everything
/// it does. The difference is the transport: each message is encrypted
/// and authenticated with a key shared with the terminal, configured in
/// the Customer Area under the terminal's *Integrations* settings (key
/// identifier, passphrase and version).
///
/// ```java
/// String passphrase = null; // load from secure storage, never ship it in code
/// AdyenLocalTerminal terminal = new AdyenLocalTerminal("192.168.1.40", "POS-1", "V400m-346403161",
///         "mykey", passphrase, 1);
/// terminal.collect(new TerminalPaymentRequest(1099, "EUR").setReference("order-7"))
///         .ready(result -> System.out.println(result));
/// ```
///
/// #### Trust
///
/// The terminal answers HTTPS on port 8443 with a certificate issued by
/// Adyen's own authority to a name no device can resolve, so the platform's
/// certificate check is skipped. What proves that an answer came from the
/// terminal is the message itself: every answer must carry an HMAC made
/// with the shared key, and one that does not is rejected. Keep the
/// passphrase out of the app's code and storage a customer can read.
public class AdyenLocalTerminal extends AdyenCloudTerminal {
    private static final byte[] SALT = ascii("AdyenNexoV1Salt");
    private static final int ITERATIONS = 4000;

    private final String keyIdentifier;
    private final int keyVersion;
    private final byte[] hmacKey;
    private final byte[] cipherKey;
    private final byte[] ivBase;

    /// #### Parameters
    ///
    /// - `host`: the terminal's IP address or host name on the shop network
    ///
    /// - `saleId`: your identifier for this point of sale, such as a till
    ///   number
    ///
    /// - `poiId`: the terminal's ID, `[model]-[serial number]`
    ///
    /// - `keyIdentifier`: the shared key's identifier
    ///
    /// - `passphrase`: the shared key's passphrase
    ///
    /// - `keyVersion`: the shared key's version
    public AdyenLocalTerminal(String host, String saleId, String poiId, String keyIdentifier, String passphrase,
            int keyVersion) {
        super(null, saleId, poiId);
        if (host == null || host.length() == 0) {
            throw new IllegalArgumentException("host");
        }
        if (keyIdentifier == null || passphrase == null) {
            throw new IllegalArgumentException("keyIdentifier and passphrase are required");
        }
        this.keyIdentifier = keyIdentifier;
        this.keyVersion = keyVersion;
        // PBKDF2-HMAC-SHA1, 80 bytes: HMAC key, AES-256 key, IV base.
        byte[] dk = Pbkdf2.derive(Hash.SHA1, utf8(passphrase), SALT, ITERATIONS, 80);
        hmacKey = slice(dk, 0, 32);
        cipherKey = slice(dk, 32, 32);
        ivBase = slice(dk, 64, 16);
        HttpTerminalTransport http = new HttpTerminalTransport();
        http.setInsecure(true);
        super.setTransport(new Encrypting(http));
        super.setEndpoint("https://" + host + ":8443");
    }

    /// Replaces the transport underneath the encryption; every message
    /// still goes through it encrypted.
    ///
    /// #### Parameters
    ///
    /// - `transport`: the transport
    @Override
    public void setTransport(TerminalTransport transport) {
        super.setTransport(new Encrypting(transport));
    }

    /// Encrypts one message as `{"SaleToPOIRequest": {"MessageHeader",
    /// "NexoBlob", "SecurityTrailer"}}`. Package-private for the tests.
    String encrypt(String message) throws IOException {
        byte[] plain = utf8(message);
        byte[] nonce = SecureRandom.bytes(16);
        byte[] cipher = Aes.cbcEncrypt(cipherKey, iv(nonce), pad(plain));
        byte[] mac = Hmac.sha256(hmacKey, plain);
        Map<String, Object> root = JSONParser.parseJSON(message);
        String category = root.containsKey("SaleToPOIResponse") ? "SaleToPOIResponse" : "SaleToPOIRequest";
        return "{" + JSONWriter.toJson(category) + ":{\"MessageHeader\":" + headerOf(message)
                + ",\"NexoBlob\":" + JSONWriter.toJson(Base64.encodeNoNewline(cipher))
                + ",\"SecurityTrailer\":{\"AdyenCryptoVersion\":1,\"KeyIdentifier\":" + JSONWriter.toJson(keyIdentifier)
                + ",\"KeyVersion\":" + keyVersion
                + ",\"Nonce\":" + JSONWriter.toJson(Base64.encodeNoNewline(nonce))
                + ",\"Hmac\":" + JSONWriter.toJson(Base64.encodeNoNewline(mac)) + "}}}";
    }

    /// Decrypts and authenticates one message; throws when the HMAC does not
    /// match. Package-private for the tests.
    String decrypt(String envelope) throws IOException {
        Map<String, Object> root = JSONParser.parseJSON(envelope);
        Object inner = root.get("SaleToPOIResponse");
        if (!(inner instanceof Map)) {
            inner = root.get("SaleToPOIRequest");
        }
        if (!(inner instanceof Map)) {
            throw new IOException("The terminal answered no Terminal API message");
        }
        Map<?, ?> msg = (Map<?, ?>) inner;
        Object blob = msg.get("NexoBlob");
        Object trailer = msg.get("SecurityTrailer");
        if (!(blob instanceof String) || !(trailer instanceof Map)) {
            throw new IOException("The terminal answered an unencrypted message");
        }
        Object nonceText = ((Map<?, ?>) trailer).get("Nonce");
        Object macText = ((Map<?, ?>) trailer).get("Hmac");
        if (!(nonceText instanceof String) || !(macText instanceof String)) {
            throw new IOException("The terminal's message has no nonce or HMAC");
        }
        byte[] nonce = Base64.decode(ascii((String) nonceText));
        byte[] cipher = Base64.decode(ascii((String) blob));
        if (nonce == null || nonce.length != 16 || cipher == null || cipher.length == 0 || cipher.length % 16 != 0) {
            throw new IOException("The terminal's message is malformed");
        }
        byte[] plain = unpad(Aes.cbcDecrypt(cipherKey, iv(nonce), cipher));
        byte[] mac = Base64.decode(ascii((String) macText));
        if (mac == null || !Hmac.constantTimeEquals(mac, Hmac.sha256(hmacKey, plain))) {
            throw new IOException("The terminal's message failed authentication; check the shared key");
        }
        return new String(plain, "UTF-8");
    }

    private byte[] iv(byte[] nonce) {
        byte[] iv = new byte[16];
        for (int i = 0; i < 16; i++) {
            iv[i] = (byte) (ivBase[i] ^ nonce[i]);
        }
        return iv;
    }

    /// The MessageHeader object of a message this class built: it holds no
    /// nested object, so it ends at the first closing brace.
    private static String headerOf(String message) throws IOException {
        String key = "\"MessageHeader\":";
        int start = message.indexOf(key);
        int end = start < 0 ? -1 : message.indexOf('}', start);
        if (end < 0) {
            throw new IOException("The message has no MessageHeader");
        }
        return message.substring(start + key.length(), end + 1);
    }

    private static byte[] pad(byte[] data) {
        int n = 16 - data.length % 16;
        byte[] out = new byte[data.length + n];
        System.arraycopy(data, 0, out, 0, data.length);
        for (int i = data.length; i < out.length; i++) {
            out[i] = (byte) n;
        }
        return out;
    }

    private static byte[] unpad(byte[] data) throws IOException {
        int n = data[data.length - 1] & 0xff;
        if (n < 1 || n > 16 || n > data.length) {
            throw new IOException("The terminal's message failed authentication; check the shared key");
        }
        return slice(data, 0, data.length - n);
    }

    private static byte[] slice(byte[] a, int from, int len) {
        byte[] out = new byte[len];
        System.arraycopy(a, from, out, 0, len);
        return out;
    }

    private static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8"); //NOPMD PreserveStackTrace - UTF-8 always exists
        }
    }

    private static byte[] ascii(String s) {
        byte[] b = new byte[s.length()];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) s.charAt(i);
        }
        return b;
    }

    /// Encrypts every request body, sends it to `/nexo`, and hands the
    /// callback the decrypted, authenticated answer. An answer that fails
    /// authentication reaches the callback as a lost answer, so a payment in
    /// flight is looked up rather than trusted.
    private final class Encrypting implements TerminalTransport {
        private final TerminalTransport inner;

        Encrypting(TerminalTransport inner) {
            this.inner = inner;
        }

        @Override
        public void send(String method, String url, Map<String, String> headers, String contentType, String body,
                final Callback callback) {
            String target = url;
            int slash = url.lastIndexOf('/');
            if (slash > url.indexOf("//") + 1) {
                target = url.substring(0, slash) + "/nexo";
            }
            String wire;
            try {
                wire = body == null ? null : encrypt(body);
            } catch (IOException e) {
                callback.onError(e);
                return;
            }
            inner.send(method, target, headers, contentType, wire, new Callback() {
                @Override
                public void onResponse(int status, String responseBody) {
                    if (responseBody == null || responseBody.trim().length() == 0
                            || status < 200 || status >= 300) {
                        callback.onResponse(status, responseBody);
                        return;
                    }
                    String plain;
                    try {
                        plain = decrypt(responseBody);
                    } catch (IOException e) {
                        callback.onError(e);
                        return;
                    }
                    callback.onResponse(status, plain);
                }

                @Override
                public void onError(Throwable error) {
                    callback.onError(error);
                }
            });
        }
    }

    /// Registers this provider with [com.codename1.payment.terminal.TerminalRegistry] as "adyen-local".
    /// Its settings:
    ///
    /// - `host`: the terminal's address on the shop network (required)
    /// - `saleId`: this POS's ID (required)
    /// - `poiId`: the terminal (required)
    /// - `keyIdentifier`: the shared key's identifier (required)
    /// - `passphrase`: the shared key's passphrase (required)
    /// - `keyVersion`: the shared key's version, default 1
    public static void register() {
        com.codename1.payment.terminal.TerminalRegistry.register("adyen-local", new Factory());
    }

    private static final class Factory implements com.codename1.payment.terminal.TerminalFactory {
        @Override
        public com.codename1.payment.terminal.PaymentTerminal create(com.codename1.payment.terminal.TerminalSettings s) {
            return new AdyenLocalTerminal(s.require("host"), s.require("saleId"), s.require("poiId"),
                    s.require("keyIdentifier"), s.require("passphrase"), s.getInt("keyVersion", 1));
        }
    }
}
