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
import com.codename1.junit.UITestBase;
import com.codename1.payment.terminal.ScriptedTransport;
import com.codename1.payment.terminal.TerminalPaymentRequest;
import com.codename1.payment.terminal.TerminalResult;
import com.codename1.util.AsyncResource;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AdyenLocalTerminalTest extends UITestBase {
    private static final String PASS = "pass1234";

    /// Adyen's own scheme, written with the JDK's crypto as the Java library
    /// does: PBKDF2WithHmacSHA1 over "AdyenNexoV1Salt", 4000 rounds, 80
    /// bytes; AES/CBC/PKCS5Padding with the IV XORed with the nonce;
    /// HmacSHA256 over the plaintext.
    private static byte[][] jdkKeys() throws Exception {
        byte[] dk = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(new PBEKeySpec(
                PASS.toCharArray(), "AdyenNexoV1Salt".getBytes(StandardCharsets.US_ASCII), 4000, 640)).getEncoded();
        byte[][] k = new byte[3][];
        k[0] = java.util.Arrays.copyOfRange(dk, 0, 32);
        k[1] = java.util.Arrays.copyOfRange(dk, 32, 64);
        k[2] = java.util.Arrays.copyOfRange(dk, 64, 80);
        return k;
    }

    private static byte[] xor(byte[] a, byte[] b) {
        byte[] o = new byte[16];
        for (int i = 0; i < 16; i++) {
            o[i] = (byte) (a[i] ^ b[i]);
        }
        return o;
    }

    private static String jdkEncrypt(String plain, boolean badMac) throws Exception {
        byte[][] k = jdkKeys();
        byte[] nonce = new byte[16];
        new java.security.SecureRandom().nextBytes(nonce);
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k[1], "AES"), new IvParameterSpec(xor(k[2], nonce)));
        byte[] blob = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(k[0], "HmacSHA256"));
        byte[] h = mac.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        if (badMac) {
            h[0] ^= 1;
        }
        java.util.Base64.Encoder e = java.util.Base64.getEncoder();
        return "{\"SaleToPOIResponse\":{\"MessageHeader\":{},\"NexoBlob\":\"" + e.encodeToString(blob)
                + "\",\"SecurityTrailer\":{\"AdyenCryptoVersion\":1,\"KeyIdentifier\":\"k\",\"KeyVersion\":1,"
                + "\"Nonce\":\"" + e.encodeToString(nonce) + "\",\"Hmac\":\"" + e.encodeToString(h) + "\"}}}";
    }

    private static AdyenLocalTerminal terminal(ScriptedTransport t) {
        AdyenLocalTerminal term = new AdyenLocalTerminal("10.0.0.5", "POS1", "V400m-1", "k", PASS, 1);
        term.setTransport(t);
        return term;
    }

    @Test
    void whatWeSendTheJdkDecryptsAndAuthenticates() throws Exception {
        ScriptedTransport t = new ScriptedTransport().drop();
        terminal(t).collect(new TerminalPaymentRequest(1099, "EUR").setReference("o-1"));
        ScriptedTransport.Sent sent = t.sent.get(0);
        assertEquals("https://10.0.0.5:8443/nexo", sent.url);
        Map<String, Object> root = JSONParser.parseJSON(sent.body);
        @SuppressWarnings("unchecked")
        Map<String, Object> req = (Map<String, Object>) root.get("SaleToPOIRequest");
        assertNotNull(req.get("MessageHeader"));
        @SuppressWarnings("unchecked")
        Map<String, Object> trailer = (Map<String, Object>) req.get("SecurityTrailer");
        assertEquals("k", trailer.get("KeyIdentifier"));
        byte[][] k = jdkKeys();
        java.util.Base64.Decoder d = java.util.Base64.getDecoder();
        byte[] nonce = d.decode((String) trailer.get("Nonce"));
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k[1], "AES"), new IvParameterSpec(xor(k[2], nonce)));
        byte[] plain = c.doFinal(d.decode((String) req.get("NexoBlob")));
        String text = new String(plain, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"PaymentRequest\""), text);
        assertTrue(text.contains("\"RequestedAmount\":10.99"), text);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(k[0], "HmacSHA256"));
        assertArrayEquals(mac.doFinal(plain), d.decode((String) trailer.get("Hmac")));
    }

    @Test
    void anAnswerTheJdkEncryptedIsDecrypted() throws Exception {
        String inner = "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":{\"Result\":\"Success\","
                + "\"AdditionalResponse\":\"pspReference=PSP1\"}}}}";
        ScriptedTransport t = new ScriptedTransport().answer(200, jdkEncrypt(inner, false));
        AsyncResource<TerminalResult> r = terminal(t).collect(new TerminalPaymentRequest(100, "EUR"));
        assertTrue(r.isDone());
        assertTrue(r.get().isApproved());
        assertEquals("PSP1", r.get().getTransactionId());
    }

    @Test
    void aForgedAnswerIsNeverTrusted() throws Exception {
        String inner = "{\"SaleToPOIResponse\":{\"PaymentResponse\":{\"Response\":{\"Result\":\"Success\"}}}}";
        AdyenLocalTerminal term = terminal(new ScriptedTransport());
        assertThrows(java.io.IOException.class, () -> term.decrypt(jdkEncrypt(inner, true)));
        assertEquals(inner, term.decrypt(jdkEncrypt(inner, false)));
    }
}
