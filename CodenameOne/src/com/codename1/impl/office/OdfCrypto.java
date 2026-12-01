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
import com.codename1.io.gzip.Deflater;
import com.codename1.io.gzip.DeflaterOutputStream;
import com.codename1.io.gzip.InflaterInputStream;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.security.Aes;
import com.codename1.security.Argon2;
import com.codename1.security.Hash;
import com.codename1.security.Hmac;
import com.codename1.security.Pbkdf2;
import com.codename1.security.SecureRandom;
import com.codename1.util.Base64;
import com.codename1.util.StringUtil;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/// Password encryption of OpenDocument packages (ODT, ODS, ODP).
///
/// Writing follows LibreOffice, which since 24.8 uses this whenever the ODF format version is
/// the latest "extended" one, its default (`UseODFWholesomeEncryption` in `sfx2/source/doc/objstor.cxx`);
/// 24.2 already reads it: wholesome
/// encryption, where the whole plain package is deflated and stored as one part,
/// `encrypted-package`, encrypted with AES-256-GCM under a key from Argon2id (3 passes, 64 MiB,
/// 4 lanes) over the SHA-256 of the password. The GCM tag is what tells a wrong password from
/// a damaged file. The outer package carries only `mimetype` and the manifest.
///
/// Reading also accepts the older per-part schemes: ODF 1.2 AES-CBC with PBKDF2-HMAC-SHA1 and a
/// SHA-256 or SHA-1 checksum over the first 1024 deflated bytes, as LibreOffice wrote it before,
/// and OpenOffice.org's Blowfish in 8 bit CFB with a SHA-1 start key and checksum.
public final class OdfCrypto {
    private static final String MANIFEST = "META-INF/manifest.xml";
    private static final String AES256 = "http://www.w3.org/2001/04/xmlenc#aes256-cbc";
    private static final String AES192 = "http://www.w3.org/2001/04/xmlenc#aes192-cbc";
    private static final String AES128 = "http://www.w3.org/2001/04/xmlenc#aes128-cbc";
    private static final String SHA256_START = "http://www.w3.org/2000/09/xmldsig#sha256";
    private static final String SHA256_1K = "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0#sha256-1k";
    private static final String AES256_GCM = "http://www.w3.org/2009/xmlenc11#aes256-gcm";
    private static final String AES192_GCM = "http://www.w3.org/2009/xmlenc11#aes192-gcm";
    private static final String AES128_GCM = "http://www.w3.org/2009/xmlenc11#aes128-gcm";
    private static final String BLOWFISH = "Blowfish CFB";
    private static final String BLOWFISH_URN = "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0#blowfish";
    private static final String PBKDF2_URN = "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0#pbkdf2";
    private static final String ARGON2ID_LO = "urn:org:documentfoundation:names:experimental:office:manifest:argon2id";
    private static final String ARGON2ID = "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0#argon2id";
    private static final String LOEXT = "urn:org:documentfoundation:names:experimental:office:xmlns:loext:1.0";
    private static final String WHOLESOME = "encrypted-package";
    private static final int MODE_CBC = 0;
    private static final int MODE_GCM = 1;
    private static final int MODE_BLOWFISH = 2;
    /// LibreOffice's defaults: three passes over 64 MiB in four lanes.
    private static final int ARGON_PASSES = 3;
    private static final int ARGON_KIB = 65536;
    private static final int ARGON_LANES = 4;
    /// Caps on what an opened file may ask of its key derivation, checked before any work. The
    /// file chooses its own parameters, so without them a hostile document could demand
    /// gigabytes or minutes before the password is even checked. LibreOffice writes Argon2id
    /// with 3 passes over 64 MiB and 4 lanes, or PBKDF2 with 100000 rounds. The caps are twice
    /// that memory, four times that Argon2 work and five times those rounds: measured on a
    /// desktop JVM 1M PBKDF2-SHA1 rounds took 1.2 s and 3 passes over 64 MiB 0.13 s, and a
    /// phone is several times slower and has far less memory to spare.
    private static final int MAX_ARGON_PASSES = 16;
    private static final int MAX_ARGON_KIB = 131072;
    private static final long MAX_ARGON_WORK_KIB = 12L * 65536;
    private static final int MAX_ITERATIONS = 500000;

    private OdfCrypto() {
    }

    /// True when `data` is an OpenDocument package whose manifest describes encrypted parts.
    public static boolean isEncrypted(byte[] data) {
        if (data == null || data.length < 4 || data[0] != 'P' || data[1] != 'K') {
            return false;
        }
        try {
            byte[] m = ZipParts.read(new ByteArrayInputStream(data), "OpenDocument package").get(MANIFEST);
            return m != null && StringUtil.newString(m).indexOf("encryption-data") >= 0;
        } catch (IOException e) {
            return false;
        }
    }

    /// Encrypts a package.
    ///
    /// #### Parameters
    ///
    /// - `pkg`: the ODT, ODS or ODP bytes
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// the encrypted package
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the package cannot be read
    public static byte[] encrypt(byte[] pkg, String password) throws IOException {
        return encryptWholesome(pkg, password, SecureRandom.bytes(16), ARGON_PASSES, ARGON_KIB, ARGON_LANES);
    }

    /// Wholesome encryption with fixed key derivation parameters, for tests; the IV is random.
    static byte[] encryptWholesome(byte[] pkg, String password, byte[] salt, int passes, int memoryKiB,
            int lanes) throws IOException {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(pkg), "OpenDocument package");
        byte[] mime = parts.get("mimetype");
        byte[] key = Argon2.argon2id(Hash.sha256(StringUtil.getBytes(password)), salt, passes, memoryKiB,
                lanes, 32);
        byte[] iv = SecureRandom.bytes(12);
        byte[] sealed = Aes.gcmEncrypt(key, iv, null, deflate(pkg));
        // XML Encryption 1.1, which defines the aes-gcm algorithm URIs, puts the IV in front
        // of the cipher text, and LibreOffice reads and writes it there (it also repeats it
        // in the manifest). Without the prefix LibreOffice cannot open the file.
        byte[] enc = new byte[iv.length + sealed.length];
        System.arraycopy(iv, 0, enc, 0, iv.length);
        System.arraycopy(sealed, 0, enc, iv.length, sealed.length);
        String version = "1.3";
        StringBuilder manifest = new StringBuilder();
        manifest.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<manifest:manifest xmlns:manifest=")
                .append("\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"")
                .append(version).append("\" xmlns:loext=\"").append(LOEXT).append("\">\n")
                // As LibreOffice writes it: the document's media type on the one entry and no
                // root entry. LibreOffice refuses a wholesome package whose root entry carries
                // the type while encrypted-package has an empty one.
                .append(" <manifest:file-entry manifest:full-path=\"").append(WHOLESOME)
                .append("\" manifest:media-type=\"").append(mime == null ? "" : xml(StringUtil.newString(mime)))
                .append("\" manifest:size=\"").append(pkg.length).append("\">\n")
                .append("  <manifest:encryption-data>\n")
                .append("   <manifest:algorithm manifest:algorithm-name=\"").append(AES256_GCM)
                .append("\" manifest:initialisation-vector=\"").append(b64(iv)).append("\"/>\n")
                .append("   <manifest:start-key-generation manifest:start-key-generation-name=\"")
                .append(SHA256_START).append("\" manifest:key-size=\"32\"/>\n")
                .append("   <manifest:key-derivation manifest:key-derivation-name=\"").append(ARGON2ID_LO)
                .append("\" manifest:key-size=\"32\" manifest:salt=\"").append(b64(salt))
                .append("\" loext:argon2-iterations=\"").append(passes)
                .append("\" loext:argon2-memory=\"").append(memoryKiB)
                .append("\" loext:argon2-lanes=\"").append(lanes).append("\"/>\n")
                .append("  </manifest:encryption-data>\n </manifest:file-entry>\n</manifest:manifest>\n");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);
        if (mime != null) {
            stored(zip, "mimetype", mime);
        }
        zip.putNextEntry(new ZipEntry(MANIFEST));
        byte[] m = StringUtil.getBytes(manifest.toString());
        zip.write(m, 0, m.length);
        zip.closeEntry();
        stored(zip, WHOLESOME, enc);
        zip.close();
        return bytes.toByteArray();
    }

    /// Encrypts part by part with AES-256-CBC and PBKDF2, the ODF 1.2 scheme LibreOffice wrote
    /// before 24.2, with a fixed salt and iteration count; the IVs are random.
    static byte[] encrypt(byte[] pkg, String password, byte[] salt, int iterations) throws IOException {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(pkg), "OpenDocument package");
        Map<String, String> types = mediaTypes(parts.get(MANIFEST));
        byte[] mime = parts.get("mimetype");
        byte[] key = Pbkdf2.hmacSha1(Hash.sha256(StringUtil.getBytes(password)), salt, iterations, 32);
        StringBuilder manifest = new StringBuilder();
        manifest.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<manifest:manifest xmlns:manifest=")
                .append("\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"1.2\">\n")
                .append(" <manifest:file-entry manifest:full-path=\"/\" manifest:version=\"1.2\"")
                .append(" manifest:media-type=\"").append(mime == null ? "" : StringUtil.newString(mime))
                .append("\"/>\n");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);
        if (mime != null) {
            stored(zip, "mimetype", mime);
        }
        List<String> names = new ArrayList<String>(parts.keySet());
        sort(names);
        for (String name : names) {
            if ("mimetype".equals(name) || MANIFEST.equals(name)) {
                continue;
            }
            byte[] plain = parts.get(name);
            byte[] deflated = deflate(plain);
            byte[] iv = SecureRandom.bytes(16);
            byte[] enc = Aes.cbcEncrypt(key, iv, pad(deflated));
            stored(zip, name, enc);
            String type = types.get(name);
            manifest.append(" <manifest:file-entry manifest:full-path=\"").append(xml(name))
                    .append("\" manifest:media-type=\"").append(type == null ? "" : xml(type))
                    .append("\" manifest:size=\"").append(plain.length).append("\">\n")
                    .append("  <manifest:encryption-data manifest:checksum-type=\"").append(SHA256_1K)
                    .append("\" manifest:checksum=\"").append(b64(checksum(deflated))).append("\">\n")
                    .append("   <manifest:algorithm manifest:algorithm-name=\"").append(AES256)
                    .append("\" manifest:initialisation-vector=\"").append(b64(iv)).append("\"/>\n")
                    .append("   <manifest:start-key-generation manifest:start-key-generation-name=\"")
                    .append(SHA256_START).append("\" manifest:key-size=\"32\"/>\n")
                    .append("   <manifest:key-derivation manifest:key-derivation-name=\"PBKDF2\"")
                    .append(" manifest:key-size=\"32\" manifest:iteration-count=\"").append(iterations)
                    .append("\" manifest:salt=\"").append(b64(salt)).append("\"/>\n")
                    .append("  </manifest:encryption-data>\n </manifest:file-entry>\n");
        }
        manifest.append("</manifest:manifest>\n");
        zip.putNextEntry(new ZipEntry(MANIFEST));
        byte[] m = StringUtil.getBytes(manifest.toString());
        zip.write(m, 0, m.length);
        zip.closeEntry();
        zip.close();
        return bytes.toByteArray();
    }

    /// Decrypts an encrypted package into a plain one.
    ///
    /// #### Parameters
    ///
    /// - `pkg`: the encrypted package
    /// - `password`: the password, or null when none is known yet
    ///
    /// #### Returns
    ///
    /// the package with every part decrypted and inflated
    ///
    /// #### Throws
    ///
    /// - `EncryptedFileException`: when the password is missing or wrong
    /// - `IOException`: when the package is damaged or uses an encryption this reader does not
    ///   support
    public static byte[] decrypt(byte[] pkg, String password) throws IOException {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(pkg), "OpenDocument package");
        byte[] manifest = parts.get(MANIFEST);
        if (manifest == null) {
            throw new IOException("The OpenDocument package has no manifest");
        }
        if (password == null) {
            throw new EncryptedFileException("This document is password protected", false);
        }
        String m = StringUtil.newString(manifest);
        Map<String, byte[]> keys = new HashMap<String, byte[]>();
        int from = 0;
        while (true) {
            int start = m.indexOf("file-entry", from);
            if (start < 0) {
                break;
            }
            int next = m.indexOf("file-entry", start + 10);
            int open = m.lastIndexOf('<', start);
            from = next < 0 ? m.length() : next;
            if (open < 0 || m.charAt(open + 1) == '/') {
                continue;
            }
            String block = m.substring(open, from);
            String entry = OoxmlCrypto.element(block, "file-entry");
            String data = OoxmlCrypto.element(block, "encryption-data");
            if (entry == null || data == null) {
                continue;
            }
            String path = unxml(OoxmlCrypto.attr(entry, "full-path"));
            byte[] enc = parts.get(path);
            if (enc == null) {
                continue;
            }
            parts.put(path, decryptPart(enc, password, data, OoxmlCrypto.element(block, "algorithm"),
                    OoxmlCrypto.element(block, "start-key-generation"),
                    OoxmlCrypto.element(block, "key-derivation"), keys));
        }
        byte[] inner = parts.get(WHOLESOME);
        if (inner != null && m.indexOf(WHOLESOME) >= 0) {
            // ODF 1.4 wholesome encryption: the whole document is one encrypted inner package
            return inner;
        }
        // the plain package must not claim to be encrypted
        parts.put(MANIFEST, StringUtil.getBytes(withoutEncryption(m)));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bytes);
        byte[] mime = parts.get("mimetype");
        if (mime != null) {
            stored(zip, "mimetype", mime);
        }
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            if (!"mimetype".equals(e.getKey())) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue(), 0, e.getValue().length);
                zip.closeEntry();
            }
        }
        zip.close();
        return bytes.toByteArray();
    }

    private static byte[] decryptPart(byte[] enc, String password, String data, String algorithm,
            String startKey, String derivation, Map<String, byte[]> keys) throws IOException {
        String alg = OoxmlCrypto.attr(algorithm, "algorithm-name");
        int keySize;
        int mode;
        if (AES256.equals(alg) || AES256_GCM.equals(alg)) {
            keySize = 32;
        } else if (AES192.equals(alg) || AES192_GCM.equals(alg)) {
            keySize = 24;
        } else if (AES128.equals(alg) || AES128_GCM.equals(alg)) {
            keySize = 16;
        } else if (BLOWFISH.equals(alg) || BLOWFISH_URN.equals(alg)) {
            keySize = 16;
        } else {
            throw new IOException("This document uses an encryption that is not supported (" + alg + ")");
        }
        if (alg.endsWith("-gcm")) {
            mode = MODE_GCM;
        } else if (alg.indexOf("lowfish") >= 0) {
            mode = MODE_BLOWFISH;
        } else {
            mode = MODE_CBC;
        }
        String kdf = OoxmlCrypto.attr(derivation, "key-derivation-name");
        boolean argon = ARGON2ID_LO.equals(kdf) || ARGON2ID.equals(kdf);
        if (!argon && !"PBKDF2".equals(kdf) && !PBKDF2_URN.equals(kdf)) {
            throw new IOException("This document uses a key derivation that is not supported (" + kdf + ")");
        }
        int declared = parse(OoxmlCrypto.attr(derivation, "key-size"));
        if (mode == MODE_BLOWFISH && declared > 0 && declared <= 56) {
            keySize = declared;
        }
        String start = startKey == null ? null : OoxmlCrypto.attr(startKey, "start-key-generation-name");
        byte[] pw = StringUtil.getBytes(password);
        byte[] startHash;
        if (start == null || "SHA1".equals(start) || "http://www.w3.org/2000/09/xmldsig#sha1".equals(start)) {
            startHash = Hash.sha1(pw);
        } else if (SHA256_START.equals(start) || "http://www.w3.org/2001/04/xmlenc#sha256".equals(start)) {
            startHash = Hash.sha256(pw);
        } else {
            throw new IOException("This document uses a start key that is not supported (" + start + ")");
        }
        String saltText = OoxmlCrypto.attr(derivation, "salt");
        if (saltText == null) {
            throw new IOException("The document's encryption parameters are not supported");
        }
        String cacheKey;
        int iterations = 0;
        int memory = 0;
        int lanes = 0;
        if (argon) {
            iterations = parse(OoxmlCrypto.attr(derivation, "argon2-iterations"));
            memory = parse(OoxmlCrypto.attr(derivation, "argon2-memory"));
            lanes = parse(OoxmlCrypto.attr(derivation, "argon2-lanes"));
            if (iterations < 1 || iterations > MAX_ARGON_PASSES || lanes < 1 || lanes > 255
                    || memory < 8 * lanes || memory > MAX_ARGON_KIB
                    || (long) iterations * memory > MAX_ARGON_WORK_KIB) {
                throw new IOException("The document's encryption parameters are not supported");
            }
            cacheKey = saltText + "/a" + iterations + "/" + memory + "/" + lanes + "/" + keySize + "/" + start;
        } else {
            iterations = parse(OoxmlCrypto.attr(derivation, "iteration-count"));
            if (iterations < 1 || iterations > MAX_ITERATIONS) {
                throw new IOException("The document's encryption parameters are not supported");
            }
            cacheKey = saltText + "/" + iterations + "/" + keySize + "/" + start;
        }
        byte[] key = keys.get(cacheKey);
        if (key == null) {
            byte[] salt = unb64(saltText);
            if (argon) {
                if (salt.length < 8) {
                    throw new IOException("The document's encryption parameters are not supported");
                }
                key = Argon2.argon2id(startHash, salt, iterations, memory, lanes, keySize);
            } else {
                key = Pbkdf2.hmacSha1(startHash, salt, iterations, keySize);
            }
            keys.put(cacheKey, key);
        }
        byte[] iv = unb64(OoxmlCrypto.attr(algorithm, "initialisation-vector"));
        if (mode == MODE_GCM) {
            if (iv.length < 1) {
                throw new IOException("The encrypted document is damaged");
            }
            // The cipher text starts with the IV (XML Encryption 1.1), as LibreOffice writes
            // it; packages that hold the bare cipher text are still accepted.
            byte[] plain = null;
            if (enc.length >= iv.length + 16 && startsWith(enc, iv)) {
                byte[] body = new byte[enc.length - iv.length];
                System.arraycopy(enc, iv.length, body, 0, body.length);
                plain = Aes.gcmDecrypt(key, iv, null, body);
            }
            if (plain == null) {
                plain = Aes.gcmDecrypt(key, iv, null, enc);
            }
            if (plain == null) {
                throw new EncryptedFileException("The password is incorrect", true);
            }
            return inflateIfDeflated(plain);
        }
        byte[] deflated;
        if (mode == MODE_BLOWFISH) {
            if (iv.length != 8) {
                throw new IOException("The encrypted document is damaged");
            }
            deflated = new Blowfish(key).cfb8Decrypt(iv, enc);
        } else {
            if (iv.length != 16 || enc.length == 0 || enc.length % 16 != 0) {
                throw new IOException("The encrypted document is damaged");
            }
            byte[] padded = Aes.cbcDecrypt(key, iv, enc);
            int padLen = padded[padded.length - 1] & 0xff;
            if (padLen < 1 || padLen > 16) {
                throw new EncryptedFileException("The password is incorrect", true);
            }
            deflated = new byte[padded.length - padLen];
            System.arraycopy(padded, 0, deflated, 0, deflated.length);
        }
        String type = OoxmlCrypto.attr(data, "checksum-type");
        byte[] expected = unb64(OoxmlCrypto.attr(data, "checksum"));
        byte[] actual;
        if (SHA256_1K.equals(type) || "http://www.w3.org/2000/09/xmldsig#sha256".equals(type)) {
            actual = Hash.sha256(first1k(deflated));
        } else if ("SHA1/1K".equals(type)
                || "urn:oasis:names:tc:opendocument:xmlns:manifest:1.0#sha1-1k".equals(type)) {
            actual = Hash.sha1(first1k(deflated));
        } else {
            throw new IOException("This document uses a checksum that is not supported (" + type + ")");
        }
        if (!Hmac.constantTimeEquals(actual, expected)) {
            throw new EncryptedFileException("The password is incorrect", true);
        }
        return inflate(deflated);
    }

    /// GCM parts are authenticated, so after the tag matched the only question is whether the
    /// writer deflated the part first, which a stored inner package (starting `PK`) did not.
    private static byte[] inflateIfDeflated(byte[] plain) throws IOException {
        if (plain.length >= 4 && plain[0] == 'P' && plain[1] == 'K' && plain[2] == 3 && plain[3] == 4) {
            return plain;
        }
        return inflate(plain);
    }

    /// The manifest with every `encryption-data` element taken out.
    private static String withoutEncryption(String m) {
        StringBuilder b = new StringBuilder();
        int from = 0;
        while (true) {
            int i = m.indexOf("encryption-data", from);
            int open = i < 0 ? -1 : m.lastIndexOf('<', i);
            int close = i < 0 ? -1 : m.indexOf("encryption-data>", i + 15);
            if (open < 0 || close < 0 || m.charAt(open + 1) == '/') {
                b.append(m.substring(from));
                return b.toString();
            }
            b.append(m.substring(from, open));
            from = close + 16;
        }
    }

    private static byte[] first1k(byte[] b) {
        if (b.length <= 1024) {
            return b;
        }
        byte[] r = new byte[1024];
        System.arraycopy(b, 0, r, 0, 1024);
        return r;
    }

    private static byte[] checksum(byte[] deflated) {
        return Hash.sha256(first1k(deflated));
    }

    /// PKCS #7 padding, which the W3C block cipher padding accepts.
    private static byte[] pad(byte[] b) {
        int n = 16 - b.length % 16;
        byte[] r = new byte[b.length + n];
        System.arraycopy(b, 0, r, 0, b.length);
        for (int i = b.length; i < r.length; i++) {
            r[i] = (byte) n;
        }
        return r;
    }

    private static byte[] deflate(byte[] b) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DeflaterOutputStream d = new DeflaterOutputStream(out, new Deflater(6, true));
        d.write(b, 0, b.length);
        d.finish();
        d.close();
        return out.toByteArray();
    }

    private static byte[] inflate(byte[] b) throws IOException {
        InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(b), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long left = ZipParts.MAX_TOTAL;
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            left -= n;
            if (left < 0) {
                throw new IOException("The document unpacks to more than " + ZipParts.MAX_TOTAL + " bytes");
            }
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    private static void stored(ZipArchiveOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipArchiveOutputStream.STORED);
        e.setSize(data.length);
        e.setCompressedSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data, 0, data.length);
        e.setCrc(crc.getValue());
        zip.putNextEntry(e);
        zip.write(data, 0, data.length);
        zip.closeEntry();
    }

    private static Map<String, String> mediaTypes(byte[] manifest) {
        Map<String, String> r = new HashMap<String, String>();
        if (manifest == null) {
            return r;
        }
        String m = StringUtil.newString(manifest);
        int from = 0;
        while (true) {
            String el = OoxmlCrypto.element(m.substring(from), "file-entry");
            if (el == null) {
                return r;
            }
            String path = OoxmlCrypto.attr(el, "full-path");
            String type = OoxmlCrypto.attr(el, "media-type");
            if (path != null && type != null) {
                r.put(unxml(path), unxml(type));
            }
            from = m.indexOf(el, from) + el.length();
        }
    }

    private static void sort(List<String> names) {
        for (int i = 1; i < names.size(); i++) {
            String k = names.get(i);
            int j = i - 1;
            while (j >= 0 && names.get(j).compareTo(k) > 0) {
                names.set(j + 1, names.get(j));
                j--;
            }
            names.set(j + 1, k);
        }
    }

    private static int parse(String s) {
        try {
            return s == null ? -1 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static byte[] unb64(String s) throws IOException {
        byte[] r = s == null ? null : Base64.decode(StringUtil.getBytes(s));
        if (r == null) {
            throw new IOException("The document's encryption information is damaged");
        }
        return r;
    }

    private static String b64(byte[] b) {
        return Base64.encodeNoNewline(b);
    }

    private static String xml(String s) {
        return StringUtil.replaceAll(StringUtil.replaceAll(StringUtil.replaceAll(s, "&", "&amp;"),
                "\"", "&quot;"), "<", "&lt;");
    }

    private static String unxml(String s) {
        if (s == null) {
            return null;
        }
        return StringUtil.replaceAll(StringUtil.replaceAll(StringUtil.replaceAll(s, "&lt;", "<"),
                "&quot;", "\""), "&amp;", "&");
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
