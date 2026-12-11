/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.mail;

import com.codename1.backend.Base64;
import com.codename1.backend.ByteSink;
import com.codename1.backend.Crypto;
import com.codename1.backend.security.crypto.KeyFiles;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Signs outgoing mail with DKIM (RFC 6376): `rsa-sha256`, relaxed header and
/// relaxed body canonicalization.
///
/// The receiver finds the public key in DNS, in a TXT record at
/// `<selector>._domainkey.<domain>`. Publish it before turning signing on.
///
/// With `cn1.mail.dkim.domain`, `cn1.mail.dkim.selector` and
/// `cn1.mail.dkim.privateKey` set, every mail [Mailers] sends is signed, over
/// SMTP and SES alike. The key is PEM text or the path of a PEM file.
///
/// ```java
/// DkimSigner signer = new DkimSigner("example.com", "mail", pem);
/// byte[] signed = signer.sign(message);
/// ```
public final class DkimSigner {
    /// The headers signed when present, in this order.
    private static final String[] DEFAULT_HEADERS = {"From", "To", "Cc", "Subject", "Date",
        "Message-ID", "MIME-Version", "Content-Type", "Reply-To"};

    private final String domain;
    private final String selector;
    private final byte[] privateKey;
    private final String[] headers;

    /// A signer for `domain` whose public key is published under `selector`.
    ///
    /// @param domain the signing domain, the `d=` tag
    /// @param selector the key's selector, the `s=` tag
    /// @param pemPrivateKey an RSA private key in PEM, PKCS#8 or PKCS#1
    /// @throws IOException when the key cannot be read
    public DkimSigner(String domain, String selector, String pemPrivateKey) throws IOException {
        this(domain, selector, pemPrivateKey, DEFAULT_HEADERS);
    }

    /// A signer that signs the named headers, the ones present, in this order.
    ///
    /// @param domain the signing domain, the `d=` tag
    /// @param selector the key's selector, the `s=` tag
    /// @param pemPrivateKey an RSA private key in PEM, PKCS#8 or PKCS#1
    /// @param headers the names of the headers to sign
    /// @throws IOException when the key cannot be read
    public DkimSigner(String domain, String selector, String pemPrivateKey, String[] headers)
            throws IOException {
        this.domain = checkTag("domain", domain);
        this.selector = checkTag("selector", selector);
        if (pemPrivateKey == null) {
            throw new IOException("A DKIM private key is required");
        }
        this.privateKey = KeyFiles.privateKey(pemPrivateKey);
        String[] copy = new String[headers.length];
        System.arraycopy(headers, 0, copy, 0, headers.length);
        this.headers = copy;
    }

    /// The signer the `cn1.mail.dkim.*` settings describe, or null when none
    /// of them is set.
    ///
    /// @param domain `cn1.mail.dkim.domain`
    /// @param selector `cn1.mail.dkim.selector`
    /// @param key `cn1.mail.dkim.privateKey`: PEM text, or the path of a PEM file
    /// @return the signer, or null
    /// @throws IOException when only some of the three are set, or the key
    /// cannot be read
    public static DkimSigner configured(String domain, String selector, String key)
            throws IOException {
        boolean d = notEmpty(domain);
        boolean s = notEmpty(selector);
        boolean k = notEmpty(key);
        if (!d && !s && !k) {
            return null;
        }
        if (!d || !s || !k) {
            throw new IOException("DKIM signing needs all of cn1.mail.dkim.domain, "
                    + "cn1.mail.dkim.selector and cn1.mail.dkim.privateKey");
        }
        String pem = key.indexOf("-----BEGIN ") >= 0 ? key : KeyFiles.read(key.trim());
        return new DkimSigner(domain.trim(), selector.trim(), pem);
    }

    /// The domain mail is signed for, the `d=` tag.
    ///
    /// @return the domain
    public String getDomain() {
        return domain;
    }

    /// The selector, the `s=` tag.
    ///
    /// @return the selector
    public String getSelector() {
        return selector;
    }

    /// `rawMessage` with a DKIM-Signature header in front of it. The message
    /// must use CRLF line ends, as `MimeWriter` writes them.
    ///
    /// @param rawMessage the message as it will be sent
    /// @return the signed message
    /// @throws IOException when signing fails
    public byte[] sign(byte[] rawMessage) throws IOException {
        return sign(rawMessage, System.currentTimeMillis() / 1000);
    }

    byte[] sign(byte[] rawMessage, long seconds) throws IOException {
        int bodyStart = bodyStart(rawMessage);
        int headerEnd = bodyStart < 0 ? rawMessage.length : bodyStart;
        List<String> fields = fields(rawMessage, headerEnd);
        String bh = Base64.encode(Crypto.sha256(relaxedBody(rawMessage, headerEnd,
                rawMessage.length)));

        StringBuilder signed = new StringBuilder();
        StringBuilder names = new StringBuilder();
        boolean[] used = new boolean[fields.size()];
        for (String h : headers) {
            boolean over = oversigned(h);
            while (true) {
                int at = last(fields, used, h);
                if (at < 0) {
                    break;
                }
                used[at] = true;
                signed.append(relaxedHeader(fields.get(at))).append("\r\n");
                appendName(names, h);
                if (!over) {
                    break;
                }
            }
            // RFC 6376 sections 5.4.2 and 8.15: naming a header once more than it
            // occurs signs its absence, so a From or Subject added or prepended in
            // transit breaks the signature instead of being shown to the reader.
            if (over) {
                appendName(names, h);
            }
        }
        String field = "DKIM-Signature: v=1; a=rsa-sha256; c=relaxed/relaxed; d=" + domain
                + "; s=" + selector + "; t=" + seconds + ";\r\n h=" + names + ";\r\n bh="
                + bh + ";\r\n b=";
        signed.append(relaxedHeader(field));
        byte[] signature = Crypto.sign(Crypto.RS256, privateKey, latin1(signed.toString()));
        String b = fold(Base64.encode(signature));
        ByteSink out = new ByteSink(rawMessage.length + field.length() + b.length() + 2);
        out.putAscii(field);
        out.putAscii(b);
        out.putAscii("\r\n");
        out.put(rawMessage, 0, rawMessage.length);
        byte[] exact = new byte[out.length()];
        System.arraycopy(out.bytes(), 0, exact, 0, exact.length);
        return exact;
    }

    /// The headers listed in `h=` once more than they occur.
    private static final String[] OVERSIGNED = {"From", "Subject", "To", "Cc", "Reply-To",
        "Date", "Message-ID"};

    private static boolean oversigned(String name) {
        for (String o : OVERSIGNED) {
            if (o.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static void appendName(StringBuilder names, String h) {
        if (names.length() > 0) {
            names.append(':');
        }
        names.append(asciiLower(h));
    }

    private static String fold(String b64) {
        StringBuilder sb = new StringBuilder(b64.length() + b64.length() / 24 + 3);
        for (int i = 0; i < b64.length(); i += 72) {
            if (i > 0) {
                sb.append("\r\n ");
            }
            sb.append(b64, i, Math.min(b64.length(), i + 72));
        }
        return sb.toString();
    }

    private static int last(List<String> fields, boolean[] used, String name) {
        for (int i = fields.size() - 1; i >= 0; i--) {
            if (!used[i] && nameOf(fields.get(i)).equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    private static String nameOf(String field) {
        int colon = field.indexOf(':');
        return colon < 0 ? field.trim() : field.substring(0, colon).trim();
    }

    /// Index of the first body byte, or -1 when the message has no blank line.
    static int bodyStart(byte[] m) {
        if (m.length >= 2 && m[0] == '\r' && m[1] == '\n') {
            return 2;
        }
        for (int i = 0; i + 3 < m.length; i++) {
            if (m[i] == '\r' && m[i + 1] == '\n' && m[i + 2] == '\r' && m[i + 3] == '\n') {
                return i + 4;
            }
        }
        return -1;
    }

    /// The header fields of `m` up to `end`, each with its folding kept, as
    /// one character a byte.
    static List<String> fields(byte[] m, int end) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = null;
        int i = 0;
        while (i < end) {
            int lineEnd = i;
            while (lineEnd < end && m[lineEnd] != '\n') {
                lineEnd++;
            }
            int contentEnd = lineEnd > i && m[lineEnd - 1] == '\r' ? lineEnd - 1 : lineEnd;
            if (contentEnd == i) {
                break;
            }
            boolean continuation = m[i] == ' ' || m[i] == '\t';
            if (continuation && cur != null) {
                cur.append("\r\n");
            } else {
                if (cur != null) {
                    out.add(cur.toString());
                }
                cur = new StringBuilder();
            }
            for (int j = i; j < contentEnd; j++) {
                cur.append((char) (m[j] & 0xff));
            }
            i = lineEnd + 1;
        }
        if (cur != null) {
            out.add(cur.toString());
        }
        return out;
    }

    /// RFC 6376 section 3.4.2: the name in lower case, the field unfolded,
    /// runs of white space as one space, none at either end of the value or
    /// around the colon. No CRLF is added.
    static String relaxedHeader(String field) {
        int colon = field.indexOf(':');
        String name = colon < 0 ? field : field.substring(0, colon);
        String value = colon < 0 ? "" : field.substring(colon + 1);
        StringBuilder sb = new StringBuilder(field.length());
        sb.append(asciiLower(name.trim())).append(':');
        int valueStart = sb.length();
        boolean space = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n') {
                continue;
            }
            if (c == ' ' || c == '\t') {
                space = true;
                continue;
            }
            if (space && sb.length() > valueStart) {
                sb.append(' ');
            }
            space = false;
            sb.append(c);
        }
        return sb.toString();
    }

    /// RFC 6376 section 3.4.4: white space runs as one space, none at a line
    /// end, no empty lines at the end, and a final CRLF unless the body is
    /// empty.
    static byte[] relaxedBody(byte[] m, int start, int end) {
        ByteSink out = new ByteSink(Math.max(16, end - start + 2));
        ByteSink line = new ByteSink(256);
        int pendingBlank = 0;
        int i = start;
        while (i < end) {
            int lineEnd = i;
            while (lineEnd < end && m[lineEnd] != '\n') {
                lineEnd++;
            }
            int contentEnd = lineEnd > i && m[lineEnd - 1] == '\r' ? lineEnd - 1 : lineEnd;
            line.reset();
            boolean space = false;
            for (int j = i; j < contentEnd; j++) {
                byte c = m[j];
                if (c == ' ' || c == '\t') {
                    space = true;
                    continue;
                }
                if (space) {
                    line.put(' ');
                    space = false;
                }
                line.put(c);
            }
            if (line.length() == 0) {
                if (lineEnd < end || contentEnd > i) {
                    pendingBlank++;
                }
            } else {
                for (; pendingBlank > 0; pendingBlank--) {
                    out.putAscii("\r\n");
                }
                out.put(line.bytes(), 0, line.length());
                out.putAscii("\r\n");
            }
            i = lineEnd + 1;
        }
        byte[] exact = new byte[out.length()];
        System.arraycopy(out.bytes(), 0, exact, 0, exact.length);
        return exact;
    }

    private static String checkTag(String what, String value) throws IOException {
        if (value == null || value.length() == 0) {
            throw new IOException("A DKIM " + what + " is required");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '.' || c == '-' || c == '_')) {
                throw new IOException("The DKIM " + what + " \"" + value
                        + "\" may hold only letters, digits, dots, hyphens and underscores");
            }
        }
        return value;
    }

    private static boolean notEmpty(String s) {
        return s != null && s.trim().length() > 0;
    }

    static String asciiLower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    private static byte[] latin1(String s) {
        byte[] out = new byte[s.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) s.charAt(i);
        }
        return out;
    }
}
