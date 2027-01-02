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
package com.codename1.impl.office;

import com.codename1.io.EncryptedFileException;
import com.codename1.security.Aes;
import com.codename1.security.Hash;
import com.codename1.security.Hmac;
import com.codename1.security.SecureRandom;
import com.codename1.util.Base64;
import com.codename1.util.StringUtil;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/// Password encryption of Office Open XML packages (DOCX, XLSX, PPTX) as MS-OFFCRYPTO defines
/// it: the package is encrypted into an `EncryptedPackage` stream and described by an
/// `EncryptionInfo` stream, both inside a compound file.
///
/// Writes Agile Encryption (2.3.4.10 to 2.3.4.15) with AES-256-CBC, SHA-512, a spin count of
/// 100000 and the data integrity HMAC; reads Agile Encryption with any AES key size and SHA
/// family hash, and Standard Encryption (2.3.4.5, AES with the SHA-1 verifier) as older Office
/// writes it.
public final class OoxmlCrypto {
    private static final int SPIN = 100000;
    /// The most spins an opened file may ask for, checked before any work. The format allows ten
    /// million, which a phone needs about a minute for; Office writes 100000, and ten times that
    /// took 0.26 s on a desktop JVM, a few seconds on a phone.
    private static final int MAX_SPIN = 1000000;
    private static final int SEGMENT = 4096;
    private static final byte[] VERIFIER_INPUT_KEY = hex("fea7d2763b4b9e79");
    private static final byte[] VERIFIER_VALUE_KEY = hex("d7aa0f6d3061344e");
    private static final byte[] SECRET_KEY = hex("146e0be7abacd0d6");
    private static final byte[] HMAC_KEY = hex("5fb2ad010cb9e1f6");
    private static final byte[] HMAC_VALUE = hex("a0677f02b22c8433");
    private static final String DS = "\u0006DataSpaces";

    private OoxmlCrypto() {
    }

    /// True when `data` is a compound file holding an encrypted Office Open XML package.
    public static boolean isEncrypted(byte[] data) {
        if (!CompoundFile.hasSignature(data)) {
            return false;
        }
        try {
            // the names alone: a package whose streams are cut short is still encrypted, and
            // is reported as needing a password rather than as not being a package at all
            java.util.Set<String> s = CompoundFile.streamNames(data);
            return s.contains("EncryptionInfo") && s.contains("EncryptedPackage");
        } catch (IOException e) {
            return false;
        }
    }

    /// Encrypts a package with Agile Encryption.
    ///
    /// #### Parameters
    ///
    /// - `pkg`: the DOCX, XLSX or PPTX bytes
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// the compound file to save in place of the package
    public static byte[] encrypt(byte[] pkg, String password) {
        return encrypt(pkg, password, SecureRandom.bytes(16), SecureRandom.bytes(16),
                SecureRandom.bytes(32), SecureRandom.bytes(16), SecureRandom.bytes(64), SPIN);
    }

    /// Encrypts with every random value given, for known-answer tests.
    static byte[] encrypt(byte[] pkg, String password, byte[] keySalt, byte[] passwordSalt,
            byte[] secret, byte[] verifier, byte[] hmacKey, int spin) {
        byte[] h = spinHash(Hash.SHA512, passwordSalt, password, spin);
        byte[] encPackage = cryptPackage(true, pkg, secret, keySalt, Hash.SHA512, pkg.length);
        byte[] hmac = Hmac.sha512(hmacKey, encPackage);
        Map<String, byte[]> streams = dataSpaces();
        streams.put("EncryptionInfo", info(h, keySalt, passwordSalt, secret, verifier, hmacKey, hmac, spin));
        streams.put("EncryptedPackage", encPackage);
        return CompoundFileWriter.write(streams);
    }

    /// Encrypts a package read from a stream into a compound file written to `out`, never
    /// holding either whole: the package is encrypted segment by segment as it is read,
    /// and the integrity code is computed over the encrypted bytes as they go out. What
    /// [#encrypt(byte[], String)] writes for the same package and random values is the
    /// same set of streams.
    ///
    /// #### Parameters
    ///
    /// - `plain`: the package; read to `size` bytes, not closed
    /// - `size`: the package's exact length
    /// - `out`: where the compound file goes; not closed
    /// - `password`: the password
    ///
    /// #### Throws
    ///
    /// - `IOException`: when reading or writing fails, or `plain` is shorter than `size`
    public static void encrypt(InputStream plain, long size, OutputStream out, String password)
            throws IOException {
        encrypt(plain, size, out, password, SecureRandom.bytes(16), SecureRandom.bytes(16),
                SecureRandom.bytes(32), SecureRandom.bytes(16), SecureRandom.bytes(64), SPIN);
    }

    /// The streaming encryption with every random value given, for tests.
    static void encrypt(final InputStream plain, final long size, OutputStream out, String password,
            final byte[] keySalt, final byte[] passwordSalt, final byte[] secret, final byte[] verifier,
            final byte[] hmacKey, final int spin) throws IOException {
        if (size < SEGMENT) {
            byte[] pkg = new byte[(int) size];
            if (fill(plain, pkg) != pkg.length) {
                throw new IOException("The package ended before " + size + " bytes");
            }
            byte[] b = encrypt(pkg, password, keySalt, passwordSalt, secret, verifier, hmacKey, spin);
            out.write(b, 0, b.length);
            return;
        }
        if (size > Integer.MAX_VALUE - 2L * SEGMENT) {
            throw new IOException("A package of " + size + " bytes is too large to encrypt");
        }
        final byte[] h = spinHash(Hash.SHA512, passwordSalt, password, spin);
        long tail = size % SEGMENT;
        long encLength = 8 + size / SEGMENT * SEGMENT + (tail + 15) / 16 * 16;
        Map<String, byte[]> small = dataSpaces();
        small.put("EncryptionInfo", info(h, keySalt, passwordSalt, secret, verifier, hmacKey, new byte[64], spin));
        CompoundFileWriter.write(out, small, "EncryptedPackage", encLength, new CompoundFileWriter.LargeStream() {
            @Override
            public Map<String, byte[]> write(OutputStream o) throws IOException {
                Hmac mac = Hmac.create(Hash.SHA512, hmacKey);
                ByteArrayOutputStream head = new ByteArrayOutputStream();
                le32(head, (int) size);
                le32(head, 0);
                byte[] hb = head.toByteArray();
                o.write(hb, 0, hb.length);
                mac.update(hb);
                byte[] seg = new byte[SEGMENT];
                byte[] index = new byte[4];
                long left = size;
                for (int n = 0; left > 0; n++) {
                    int len = (int) Math.min(SEGMENT, left);
                    byte[] block = len == SEGMENT ? seg : new byte[(len + 15) / 16 * 16];
                    if (fill(plain, block, len) != len) {
                        throw new IOException("The package ended before " + size + " bytes");
                    }
                    index[0] = (byte) n;
                    index[1] = (byte) (n >> 8);
                    index[2] = (byte) (n >> 16);
                    index[3] = (byte) (n >> 24);
                    byte[] r = Aes.cbcEncrypt(secret, iv(Hash.SHA512, keySalt, index), block);
                    o.write(r, 0, r.length);
                    mac.update(r);
                    left -= len;
                }
                Map<String, byte[]> fin = dataSpaces();
                fin.put("EncryptionInfo", info(h, keySalt, passwordSalt, secret, verifier, hmacKey, mac.doFinal(),
                        spin));
                return fin;
            }
        });
    }

    private static int fill(InputStream in, byte[] b) throws IOException {
        return fill(in, b, b.length);
    }

    private static int fill(InputStream in, byte[] b, int len) throws IOException {
        int n = 0;
        while (n < len) {
            int r = in.read(b, n, len - n);
            if (r < 0) {
                break;
            }
            n += r;
        }
        return n;
    }

    private static Map<String, byte[]> dataSpaces() {
        Map<String, byte[]> streams = new LinkedHashMap<String, byte[]>();
        streams.put(DS + "/Version", dataSpaceVersion());
        streams.put(DS + "/DataSpaceMap", dataSpaceMap());
        streams.put(DS + "/DataSpaceInfo/StrongEncryptionDataSpace", dataSpaceDefinition());
        streams.put(DS + "/TransformInfo/StrongEncryptionTransform/\u0006Primary", transformInfo());
        return streams;
    }

    // the EncryptionInfo stream; every value in it has a fixed length, so a placeholder
    // integrity code gives the final length before the package is encrypted
    private static byte[] info(byte[] h, byte[] keySalt, byte[] passwordSalt, byte[] secret, byte[] verifier,
            byte[] hmacKey, byte[] hmac, int spin) {
        byte[] verifierHash = Hash.sha512(verifier);
        String encVerifierInput = b64(Aes.cbcEncrypt(blockKey(Hash.SHA512, h, VERIFIER_INPUT_KEY, 32),
                passwordSalt, verifier));
        String encVerifierValue = b64(Aes.cbcEncrypt(blockKey(Hash.SHA512, h, VERIFIER_VALUE_KEY, 32),
                passwordSalt, verifierHash));
        String encKey = b64(Aes.cbcEncrypt(blockKey(Hash.SHA512, h, SECRET_KEY, 32), passwordSalt, secret));
        String encHmacKey = b64(Aes.cbcEncrypt(secret, iv(Hash.SHA512, keySalt, HMAC_KEY), hmacKey));
        String encHmacValue = b64(Aes.cbcEncrypt(secret, iv(Hash.SHA512, keySalt, HMAC_VALUE), hmac));
        String params = " saltSize=\"16\" blockSize=\"16\" keyBits=\"256\" hashSize=\"64\""
                + " cipherAlgorithm=\"AES\" cipherChaining=\"ChainingModeCBC\" hashAlgorithm=\"SHA512\"";
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\r\n"
                + "<encryption xmlns=\"http://schemas.microsoft.com/office/2006/encryption\""
                + " xmlns:p=\"http://schemas.microsoft.com/office/2006/keyEncryptor/password\""
                + " xmlns:c=\"http://schemas.microsoft.com/office/2006/keyEncryptor/certificate\">"
                + "<keyData" + params + " saltValue=\"" + b64(keySalt) + "\"/>"
                + "<dataIntegrity encryptedHmacKey=\"" + encHmacKey + "\" encryptedHmacValue=\""
                + encHmacValue + "\"/>"
                + "<keyEncryptors><keyEncryptor uri=\"http://schemas.microsoft.com/office/2006/keyEncryptor/password\">"
                + "<p:encryptedKey spinCount=\"" + spin + "\"" + params + " saltValue=\"" + b64(passwordSalt)
                + "\" encryptedVerifierHashInput=\"" + encVerifierInput + "\" encryptedVerifierHashValue=\""
                + encVerifierValue + "\" encryptedKeyValue=\"" + encKey + "\"/>"
                + "</keyEncryptor></keyEncryptors></encryption>";
        ByteArrayOutputStream info = new ByteArrayOutputStream();
        le16(info, 4);
        le16(info, 4);
        le32(info, 0x40);
        byte[] x = StringUtil.getBytes(xml);
        info.write(x, 0, x.length);
        return info.toByteArray();
    }

    /// Decrypts an encrypted package.
    ///
    /// #### Parameters
    ///
    /// - `data`: the compound file
    /// - `password`: the password, or null when none is known yet
    ///
    /// #### Returns
    ///
    /// the DOCX, XLSX or PPTX bytes
    ///
    /// #### Throws
    ///
    /// - `EncryptedFileException`: when the password is missing or wrong
    /// - `IOException`: when the file is damaged, fails its integrity check or uses an
    ///   encryption this reader does not support
    public static byte[] decrypt(byte[] data, String password) throws IOException {
        if (password == null && isEncrypted(data)) {
            // asked before the streams are read, so a file damaged past its names still
            // says what it needs
            throw new EncryptedFileException("This document is password protected", false);
        }
        Map<String, byte[]> s = CompoundFile.read(data);
        byte[] info = s.get("EncryptionInfo");
        byte[] pkg = s.get("EncryptedPackage");
        if (info == null || pkg == null || info.length < 8 || pkg.length < 8) {
            throw new IOException("The file is not an encrypted Office document");
        }
        if (password == null) {
            throw new EncryptedFileException("This document is password protected", false);
        }
        int major = u16(info, 0);
        int minor = u16(info, 2);
        if (minor == 4 && (major == 4 || major == 3)) {
            return decryptAgile(info, pkg, password);
        }
        if (minor == 2 && (major >= 2 && major <= 4)) {
            return decryptStandard(info, pkg, password);
        }
        throw new IOException("This document uses an encryption that is not supported (version "
                + major + "." + minor + ")");
    }

    /// The keys an agile encrypted package is read with, derived from its password.
    static final class AgileKey {
        final byte[] secret;
        final byte[] keySalt;
        final byte[] hmacKey;
        final byte[] hmacValue;
        final String hash;

        AgileKey(byte[] secret, byte[] keySalt, byte[] hmacKey, byte[] hmacValue, String hash) {
            this.secret = secret;
            this.keySalt = keySalt;
            this.hmacKey = hmacKey;
            this.hmacValue = hmacValue;
            this.hash = hash;
        }

        /// The IV of one 4096-byte segment of the package.
        byte[] segmentIv(int n) {
            byte[] index = {(byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) (n >> 24)};
            return iv(hash, keySalt, index);
        }

        /// A fresh HMAC over the encrypted package, to be compared with [#hmacValue].
        Hmac mac() {
            return Hmac.create(hash, trim(hmacKey, Hash.create(hash).digestLength()));
        }
    }

    /// Derives the keys of an agile `EncryptionInfo` stream from the password.
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the stream is not agile, is damaged, or the password is wrong
    static AgileKey agileKey(byte[] info, String password) throws IOException {
        if (info.length < 8 || ZipParts.u16(info, 2) != 4 || (ZipParts.u16(info, 0) != 4 && ZipParts.u16(info, 0) != 3)) {
            throw new IOException("The document's encryption cannot be read a part at a time");
        }
        String xml = StringUtil.newString(info, 8, info.length - 8);
        String keyData = element(xml, "keyData");
        String encKey = element(xml, "encryptedKey");
        String integrity = element(xml, "dataIntegrity");
        if (keyData == null || encKey == null) {
            throw new IOException("The document's encryption information is damaged");
        }
        if (integrity == null) {
            // Agile encryption requires dataIntegrity (MS-OFFCRYPTO 2.3.4.10). Without it the
            // package would be decrypted unauthenticated, and CBC lets whoever strips the
            // element change the plaintext unnoticed. Standard encryption has no HMAC by
            // design and stays readable.
            throw new IOException("The document's encryption has no integrity check, so it cannot be trusted");
        }
        checkCipher(keyData);
        checkCipher(encKey);
        String keyHash = hashName(attr(keyData, "hashAlgorithm"));
        String pwHash = hashName(attr(encKey, "hashAlgorithm"));
        int keyBits = number(encKey, "keyBits");
        int dataKeyBits = number(keyData, "keyBits");
        int spin = number(encKey, "spinCount");
        if (spin < 0 || spin > MAX_SPIN || !aesBits(keyBits) || !aesBits(dataKeyBits) || number(encKey, "saltSize") < 1) {
            throw new IOException("The document's encryption parameters are not supported");
        }
        byte[] pwSalt = unb64(attr(encKey, "saltValue"));
        byte[] keySalt = unb64(attr(keyData, "saltValue"));
        byte[] h = spinHash(pwHash, pwSalt, password, spin);
        byte[] pwIv = fit(pwSalt, 16);
        byte[] verifier = decryptBlocks(blockKey(pwHash, h, VERIFIER_INPUT_KEY, keyBits / 8), pwIv,
                unb64(attr(encKey, "encryptedVerifierHashInput")));
        byte[] expected = decryptBlocks(blockKey(pwHash, h, VERIFIER_VALUE_KEY, keyBits / 8), pwIv,
                unb64(attr(encKey, "encryptedVerifierHashValue")));
        byte[] actual = Hash.create(pwHash).digest(trim(verifier, number(encKey, "saltSize")));
        if (expected.length < actual.length || !Hmac.constantTimeEquals(actual, trim(expected, actual.length))) {
            throw new EncryptedFileException("The password is incorrect", true);
        }
        byte[] secret = trim(decryptBlocks(blockKey(pwHash, h, SECRET_KEY, keyBits / 8), pwIv,
                unb64(attr(encKey, "encryptedKeyValue"))), dataKeyBits / 8);
        byte[] hmacKey = decryptBlocks(secret, iv(keyHash, keySalt, HMAC_KEY),
                unb64(attr(integrity, "encryptedHmacKey")));
        byte[] hmacValue = decryptBlocks(secret, iv(keyHash, keySalt, HMAC_VALUE),
                unb64(attr(integrity, "encryptedHmacValue")));
        return new AgileKey(secret, keySalt, hmacKey, hmacValue, keyHash);
    }

    private static byte[] decryptAgile(byte[] info, byte[] pkg, String password) throws IOException {
        AgileKey k = agileKey(info, password);
        byte[] secret = k.secret;
        byte[] keySalt = k.keySalt;
        byte[] hmacValue = k.hmacValue;
        String keyHash = k.hash;
        Hmac mac = k.mac();
        byte[] tag = mac.doFinal(pkg);
        if (hmacValue.length < tag.length || !Hmac.constantTimeEquals(tag, trim(hmacValue, tag.length))) {
            throw new IOException("The document failed its integrity check: it was changed or damaged");
        }
        long size = u32(pkg, 0) | ((long) u32(pkg, 4) << 32);
        if (size < 0 || size > pkg.length - 8) {
            throw new IOException("The encrypted document is damaged");
        }
        return cryptPackage(false, pkg, secret, keySalt, keyHash, (int) size);
    }

    private static byte[] decryptStandard(byte[] info, byte[] pkg, String password) throws IOException {
        if (info.length < 12) {
            throw new IOException("The document's encryption information is damaged");
        }
        // compared as longs: a size near 2^31 must not wrap past the check
        long headerSize = u32(info, 8);
        int h = 12;
        if (headerSize < 32 || h + headerSize + 40 > info.length) {
            throw new IOException("The document's encryption information is damaged");
        }
        int algId = (int) u32(info, h + 8);
        int keyBits = (int) u32(info, h + 16);
        if (algId != 0x660E && algId != 0x660F && algId != 0x6610) {
            throw new IOException("This document uses RC4 encryption, which is not supported");
        }
        if (keyBits == 0) {
            keyBits = 128;
        }
        if (!aesBits(keyBits)) {
            throw new IOException("The document's encryption parameters are not supported");
        }
        int v = h + (int) headerSize;
        int saltSize = (int) u32(info, v);
        if (saltSize != 16 || v + 4 + 16 + 16 + 4 + 32 > info.length) {
            throw new IOException("The document's encryption information is damaged");
        }
        byte[] salt = slice(info, v + 4, 16);
        byte[] encVerifier = slice(info, v + 20, 16);
        byte[] encVerifierHash = slice(info, v + 40, 32);
        byte[] hash = spinHash(Hash.SHA1, salt, password, 50000);
        Hash sha = Hash.create(Hash.SHA1);
        sha.update(hash);
        sha.update(new byte[4]);
        byte[] hfinal = sha.digest();
        byte[] x1 = Hash.sha1(xorPad(hfinal, 0x36));
        byte[] x2 = Hash.sha1(xorPad(hfinal, 0x5c));
        byte[] x3 = new byte[40];
        System.arraycopy(x1, 0, x3, 0, 20);
        System.arraycopy(x2, 0, x3, 20, 20);
        byte[] key = trim(x3, keyBits / 8);
        byte[] verifier = Aes.ecbDecrypt(key, encVerifier);
        byte[] verifierHash = trim(Aes.ecbDecrypt(key, encVerifierHash), 20);
        if (!Hmac.constantTimeEquals(Hash.sha1(verifier), verifierHash)) {
            throw new EncryptedFileException("The password is incorrect", true);
        }
        long size = u32(pkg, 0) | ((long) u32(pkg, 4) << 32);
        int body = (pkg.length - 8) / 16 * 16;
        if (size < 0 || size > body) {
            throw new IOException("The encrypted document is damaged");
        }
        return trim(Aes.ecbDecrypt(key, slice(pkg, 8, body)), (int) size);
    }

    private static byte[] cryptPackage(boolean encrypt, byte[] in, byte[] secret, byte[] keySalt,
            String hash, int size) throws IllegalArgumentException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int off = 0;
        int end = size;
        if (encrypt) {
            le32(out, size);
            le32(out, 0);
        } else {
            off = 8;
            end = in.length;
        }
        byte[] index = new byte[4];
        for (int seg = 0; off < end; seg++) {
            int n = Math.min(SEGMENT, end - off);
            int padded = (n + 15) / 16 * 16;
            byte[] block = new byte[padded];
            System.arraycopy(in, off, block, 0, Math.min(n, in.length - off));
            index[0] = (byte) seg;
            index[1] = (byte) (seg >> 8);
            index[2] = (byte) (seg >> 16);
            index[3] = (byte) (seg >> 24);
            byte[] iv = iv(hash, keySalt, index);
            byte[] r = encrypt ? Aes.cbcEncrypt(secret, iv, block) : Aes.cbcDecrypt(secret, iv, block);
            out.write(r, 0, r.length);
            off += n;
        }
        byte[] r = out.toByteArray();
        return encrypt ? r : trim(r, size);
    }

    /// H0 = H(salt + password as UTF-16LE), then `spin` rounds of H(round as LE32 + previous).
    static byte[] spinHash(String hash, byte[] salt, String password, int spin) {
        Hash h = Hash.create(hash);
        h.update(salt);
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            h.update((byte) c);
            h.update((byte) (c >> 8));
        }
        byte[] cur = h.digest();
        byte[] round = new byte[4];
        for (int i = 0; i < spin; i++) {
            round[0] = (byte) i;
            round[1] = (byte) (i >> 8);
            round[2] = (byte) (i >> 16);
            round[3] = (byte) (i >> 24);
            h.update(round);
            h.update(cur);
            cur = h.digest();
        }
        return cur;
    }

    private static byte[] blockKey(String hash, byte[] h, byte[] block, int length) {
        Hash d = Hash.create(hash);
        d.update(h);
        d.update(block);
        return fit(d.digest(), length);
    }

    private static byte[] iv(String hash, byte[] salt, byte[] block) {
        Hash d = Hash.create(hash);
        d.update(salt);
        d.update(block);
        return fit(d.digest(), 16);
    }

    /// Truncates, or pads with 0x36 as the spec asks.
    private static byte[] fit(byte[] b, int length) {
        byte[] r = new byte[length];
        for (int i = 0; i < length; i++) {
            r[i] = i < b.length ? b[i] : 0x36;
        }
        return r;
    }

    private static byte[] decryptBlocks(byte[] key, byte[] iv, byte[] data) throws IOException {
        if (data.length == 0 || data.length % 16 != 0) {
            throw new IOException("The document's encryption information is damaged");
        }
        return Aes.cbcDecrypt(key, iv, data);
    }

    private static byte[] xorPad(byte[] h, int pad) {
        byte[] b = new byte[64];
        for (int i = 0; i < 64; i++) {
            b[i] = (byte) (pad ^ (i < h.length ? h[i] : 0));
        }
        return b;
    }

    private static void checkCipher(String el) throws IOException {
        if (!"AES".equals(attr(el, "cipherAlgorithm")) || !"ChainingModeCBC".equals(attr(el, "cipherChaining"))) {
            throw new IOException("This document uses an encryption that is not supported ("
                    + attr(el, "cipherAlgorithm") + ")");
        }
    }

    private static boolean aesBits(int bits) {
        return bits == 128 || bits == 192 || bits == 256;
    }

    private static String hashName(String n) throws IOException {
        if ("SHA512".equals(n) || "SHA-512".equals(n)) {
            return Hash.SHA512;
        }
        if ("SHA384".equals(n) || "SHA-384".equals(n)) {
            return Hash.SHA384;
        }
        if ("SHA256".equals(n) || "SHA-256".equals(n)) {
            return Hash.SHA256;
        }
        if ("SHA1".equals(n) || "SHA-1".equals(n)) {
            return Hash.SHA1;
        }
        throw new IOException("This document uses a hash that is not supported (" + n + ")");
    }

    /// The start tag of the first element with this local name, whatever its prefix.
    static String element(String xml, String local) {
        int from = 0;
        while (true) {
            int i = xml.indexOf(local, from);
            if (i < 0) {
                return null;
            }
            int after = i + local.length();
            char before = i > 0 ? xml.charAt(i - 1) : ' ';
            char next = after < xml.length() ? xml.charAt(after) : ' ';
            if ((before == '<' || before == ':') && (next == ' ' || next == '/' || next == '>'
                    || next == '\t' || next == '\r' || next == '\n')) {
                int start = xml.lastIndexOf('<', i);
                int end = xml.indexOf('>', after);
                if (start >= 0 && end > 0) {
                    return xml.substring(start, end + 1);
                }
            }
            from = after;
        }
    }

    /// The value of an attribute of a start tag, matched on its whole name.
    static String attr(String el, String name) {
        if (el == null) {
            return null;
        }
        int from = 0;
        while (true) {
            int i = el.indexOf(name, from);
            if (i < 0) {
                return null;
            }
            int eq = i + name.length();
            char before = i > 0 ? el.charAt(i - 1) : ' ';
            int sign = blanks(el, eq);
            if ((before == ' ' || before == '\t' || before == '\r' || before == '\n' || before == ':')
                    && sign < el.length() && el.charAt(sign) == '=') {
                int open = blanks(el, sign + 1);
                char q = open < el.length() ? el.charAt(open) : ' ';
                int close = el.indexOf(q, open + 1);
                if ((q == '"' || q == '\'') && close > 0) {
                    return el.substring(open + 1, close);
                }
            }
            from = eq;
        }
    }

    // where the white space at `i` ends, which XML allows on both sides of the equals sign
    private static int blanks(String s, int i) {
        int at = i;
        while (at < s.length() && (s.charAt(at) == ' ' || s.charAt(at) == '\t' || s.charAt(at) == '\r'
                || s.charAt(at) == '\n')) {
            at++;
        }
        return at;
    }

    private static int number(String el, String name) throws IOException {
        String v = attr(el, name);
        try {
            return Integer.parseInt(v == null ? "" : v.trim());
        } catch (NumberFormatException e) {
            throw new IOException("The document's encryption information is damaged (" + name + ")"); //NOPMD PreserveStackTrace - the device library has no constructor that takes a cause
        }
    }

    private static byte[] unb64(String s) throws IOException {
        if (s == null) {
            throw new IOException("The document's encryption information is damaged");
        }
        byte[] r = Base64.decode(StringUtil.getBytes(s));
        if (r == null) {
            throw new IOException("The document's encryption information is damaged");
        }
        return r;
    }

    private static String b64(byte[] b) {
        return Base64.encodeNoNewline(b);
    }

    private static byte[] dataSpaceVersion() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        lpp4(o, "Microsoft.Container.DataSpaces");
        for (int i = 0; i < 3; i++) {
            le16(o, 1);
            le16(o, 0);
        }
        return o.toByteArray();
    }

    private static byte[] dataSpaceMap() {
        ByteArrayOutputStream e = new ByteArrayOutputStream();
        le32(e, 1);
        le32(e, 0);
        lpp4(e, "EncryptedPackage");
        lpp4(e, "StrongEncryptionDataSpace");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        le32(o, 8);
        le32(o, 1);
        le32(o, e.size() + 4);
        byte[] b = e.toByteArray();
        o.write(b, 0, b.length);
        return o.toByteArray();
    }

    private static byte[] dataSpaceDefinition() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        le32(o, 8);
        le32(o, 1);
        lpp4(o, "StrongEncryptionTransform");
        return o.toByteArray();
    }

    private static byte[] transformInfo() {
        ByteArrayOutputStream id = new ByteArrayOutputStream();
        le32(id, 1);
        lpp4(id, "{FF9A3F03-56EF-4613-BDD5-5A41C1D07246}");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        le32(o, id.size() + 4);
        byte[] b = id.toByteArray();
        o.write(b, 0, b.length);
        lpp4(o, "Microsoft.Container.EncryptionTransform");
        for (int i = 0; i < 3; i++) {
            le16(o, 1);
            le16(o, 0);
        }
        // EncryptionTransformInfo: an empty name, block size, cipher mode and reserved
        le32(o, 0);
        le32(o, 0);
        le32(o, 0);
        le32(o, 4);
        return o.toByteArray();
    }

    /// A UNICODE-LP-P4: the byte length, the UTF-16LE characters, padded to four bytes.
    private static void lpp4(ByteArrayOutputStream o, String s) {
        le32(o, s.length() * 2);
        for (int i = 0; i < s.length(); i++) {
            le16(o, s.charAt(i));
        }
        if (s.length() % 2 != 0) {
            le16(o, 0);
        }
    }

    private static void le16(ByteArrayOutputStream o, int v) {
        o.write(v & 0xff);
        o.write((v >> 8) & 0xff);
    }

    private static void le32(ByteArrayOutputStream o, int v) {
        le16(o, v);
        le16(o, v >> 16);
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static long u32(byte[] b, int o) {
        return (u16(b, o) | ((long) u16(b, o + 2) << 16)) & 0xffffffffL;
    }

    private static byte[] slice(byte[] b, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(b, off, r, 0, len);
        return r;
    }

    private static byte[] trim(byte[] b, int len) {
        if (len >= b.length || len < 0) {
            return b;
        }
        return slice(b, 0, len);
    }

    private static byte[] hex(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) {
            r[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return r;
    }
}
