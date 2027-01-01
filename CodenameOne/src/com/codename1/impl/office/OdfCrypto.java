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
import com.codename1.security.Cipher;
import com.codename1.security.CryptoException;
import com.codename1.security.Hash;
import com.codename1.security.Hmac;
import com.codename1.security.Pbkdf2;
import com.codename1.security.SecretKey;
import com.codename1.security.SecureRandom;
import com.codename1.util.Base64;
import com.codename1.util.StringUtil;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
/// and OpenOffice.org's Blowfish in 64 bit CFB with a SHA-1 start key and checksum.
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
    // what 256 keys at LibreOffice's default of 100000 iterations take, and 16 costly Argon2 keys
    private static final long MAX_PBKDF2_WORK_TOTAL = 256L * 100000;
    private static final long MAX_ARGON_WORK_TOTAL = 16 * MAX_ARGON_WORK_KIB;

    private OdfCrypto() {
    }

    /// The keys one package derived, by their parameters, and the work spent deriving them.
    private static final class DerivedKeys {
        final Map<String, byte[]> map = new HashMap<String, byte[]>();
        long pbkdf2Work;
        long argonWork;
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
        byte[] sealed = Cipher.aesEncrypt(Cipher.AES_GCM, new SecretKey("AES", key), iv, null, deflate(pkg));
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
    /// before 24.2, with a fixed iteration count and random IVs. A null `salt` salts every part
    /// apart, as older packages do, so each part has a key of its own.
    static byte[] encrypt(byte[] pkg, String password, byte[] salt, int iterations) throws IOException {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(pkg), "OpenDocument package");
        Map<String, String> types = mediaTypes(parts.get(MANIFEST));
        byte[] mime = parts.get("mimetype");
        byte[] start = Hash.sha256(StringUtil.getBytes(password));
        byte[] key = salt == null ? null : Pbkdf2.hmacSha1(start, salt, iterations, 32);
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
            byte[] partSalt = salt == null ? SecureRandom.bytes(16) : salt;
            byte[] partKey = key == null ? Pbkdf2.hmacSha1(start, partSalt, iterations, 32) : key;
            byte[] enc = Aes.cbcEncrypt(partKey, iv, pad(deflated));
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
                    .append("\" manifest:salt=\"").append(b64(partSalt)).append("\"/>\n")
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
        DerivedKeys keys = new DerivedKeys();
        // each part is decrypted once: a manifest naming one part many times, with a new salt
        // each time, would otherwise derive a key per repeat
        Map<String, Boolean> done = new HashMap<String, Boolean>();
        int from = 0;
        long[] left = budget(parts);
        for (int open = entryTag(m, 0); open >= 0; open = from) {
            from = entryTag(m, open + 1);
            String block = m.substring(open, from < 0 ? m.length() : from);
            String entry = OoxmlCrypto.element(block, "file-entry");
            String data = OoxmlCrypto.element(block, "encryption-data");
            if (entry == null || data == null) {
                continue;
            }
            String path = unxml(OoxmlCrypto.attr(entry, "full-path"));
            byte[] enc = parts.get(path);
            if (enc == null || done.containsKey(path)) {
                continue;
            }
            done.put(path, Boolean.TRUE);
            String algorithm = OoxmlCrypto.element(block, "algorithm");
            String startKey = OoxmlCrypto.element(block, "start-key-generation");
            String derivation = OoxmlCrypto.element(block, "key-derivation");
            byte[] plain;
            try {
                plain = decryptPart(enc, password, data, algorithm, startKey, derivation, keys, false, left);
            } catch (EncryptedFileException wrong) {
                if (!sha1Affected(StringUtil.getBytes(password).length) || !sha1Start(startKey)) {
                    throw wrong;
                }
                // OpenOffice.org and LibreOffice before 6.0.1 hashed a password of 52 to 55
                // bytes (mod 64) with a broken SHA-1, for the start key and the 1K checksum
                // alike (tdf#114939); LibreOffice still opens those packages, so retry so.
                plain = decryptPart(enc, password, data, algorithm, startKey, derivation, keys, true, left);
            }
            parts.put(path, plain);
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

    /// Decrypts the parts of a per-entry encrypted package read with
    /// `ZipParts.readFile`, leaving each sound and movie in the file: its [ClipSource] is
    /// given the key and IV and decrypts only when it is played or saved.
    ///
    /// #### Parameters
    ///
    /// - `parts`: the parts read, decrypted in place
    /// - `media`: the clips left in the file
    /// - `password`: the password
    ///
    /// #### Returns
    ///
    /// false, with nothing changed, for a package this cannot read so: wholesome encryption,
    /// or a clip encrypted other than with AES-CBC and a SHA-256 checksum
    ///
    /// #### Throws
    ///
    /// - `EncryptedFileException`: when the password is wrong
    /// - `IOException`: when the package is damaged or its encryption is not supported
    public static boolean decryptParts(Map<String, byte[]> parts, Map<String, ClipSource> media, String password)
            throws IOException {
        byte[] manifest = parts.get(MANIFEST);
        if (manifest == null || parts.containsKey(WHOLESOME) || password == null) {
            return false;
        }
        String m = StringUtil.newString(manifest);
        List<String[]> blocks = new ArrayList<String[]>();
        int from = 0;
        for (int open = entryTag(m, 0); open >= 0; open = from) {
            from = entryTag(m, open + 1);
            String block = m.substring(open, from < 0 ? m.length() : from);
            String entry = OoxmlCrypto.element(block, "file-entry");
            String data = OoxmlCrypto.element(block, "encryption-data");
            if (entry == null || data == null) {
                continue;
            }
            String path = unxml(OoxmlCrypto.attr(entry, "full-path"));
            String algorithm = OoxmlCrypto.element(block, "algorithm");
            if (media.containsKey(path)) {
                String alg = algorithm == null ? null : OoxmlCrypto.attr(algorithm, "algorithm-name");
                if (!AES256.equals(alg) && !AES192.equals(alg) && !AES128.equals(alg)
                        || !SHA256_1K.equals(OoxmlCrypto.attr(data, "checksum-type"))
                        || parse(OoxmlCrypto.attr(entry, "size")) < 0) {
                    return false;
                }
            }
            blocks.add(new String[] {path, entry, data, algorithm, OoxmlCrypto.element(block, "start-key-generation"),
                    OoxmlCrypto.element(block, "key-derivation")});
        }
        DerivedKeys keys = new DerivedKeys();
        long[] left = budget(parts);
        Map<String, byte[]> plain = new HashMap<String, byte[]>();
        for (String[] b : blocks) {
            byte[] enc = parts.get(b[0]);
            // a clip is an empty placeholder in the parts; its source decrypts it
            if (enc == null || media.containsKey(b[0])) {
                continue;
            }
            byte[] p;
            try {
                p = decryptPart(enc, password, b[2], b[3], b[4], b[5], keys, false, left);
            } catch (EncryptedFileException wrong) {
                if (!sha1Affected(StringUtil.getBytes(password).length) || !sha1Start(b[4])) {
                    throw wrong;
                }
                p = decryptPart(enc, password, b[2], b[3], b[4], b[5], keys, true, left);
            }
            plain.put(b[0], p);
        }
        for (String[] b : blocks) {
            ClipSource clip = media.get(b[0]);
            if (clip == null) {
                continue;
            }
            String alg = OoxmlCrypto.attr(b[3], "algorithm-name");
            int keySize = AES256.equals(alg) ? 32 : AES192.equals(alg) ? 24 : 16;
            byte[] key = deriveKey(password, MODE_CBC, keySize, b[4], b[5], keys, false);
            byte[] iv = unb64(OoxmlCrypto.attr(b[3], "initialisation-vector"));
            if (iv.length != 16) {
                throw new IOException("The encrypted document is damaged");
            }
            clip.decryptWith(key, iv, unb64(OoxmlCrypto.attr(b[2], "checksum")),
                    parse(OoxmlCrypto.attr(b[1], "size")));
        }
        parts.putAll(plain);
        parts.put(MANIFEST, StringUtil.getBytes(withoutEncryption(m)));
        return true;
    }

    /// Writes a per-entry encrypted OpenDocument package as it is produced, never holding a
    /// clip whole: each entry is deflated, AES-256-CBC encrypted under a PBKDF2 key with its
    /// own IV and stored. A stored entry's size and CRC precede its bytes, so a streamed
    /// entry is encrypted twice from its source -- deflate and CBC with a fixed key and IV
    /// give the same bytes both times -- once to measure it and once to write it; nothing
    /// but the finished package is written anywhere.
    ///
    /// Not an end-user API: the presentation writer uses it.
    public static final class PackageWriter {
        private static final int ITERATIONS = 100000;
        private final ZipArchiveOutputStream zip;
        private final byte[] salt = SecureRandom.bytes(16);
        private final byte[] key;
        // {name, plain size, IV, checksum}
        private final List<String[]> entries = new ArrayList<String[]>();

        /// Where a streamed entry's bytes come from; opened twice.
        public interface Source {
            /// Opens the entry's plain bytes.
            ///
            /// #### Returns
            ///
            /// a stream the writer closes
            ///
            /// #### Throws
            ///
            /// - `IOException`: when the bytes cannot be read
            InputStream open() throws IOException;
        }

        /// A writer into `out`, which is left open.
        ///
        /// #### Parameters
        ///
        /// - `out`: the destination
        /// - `password`: the password, not empty
        public PackageWriter(OutputStream out, String password) {
            zip = new ZipArchiveOutputStream(out);
            key = Pbkdf2.hmacSha1(Hash.sha256(StringUtil.getBytes(password)), salt, ITERATIONS, 32);
        }

        /// Stores an entry unencrypted: the `mimetype`, which must come first.
        ///
        /// #### Parameters
        ///
        /// - `name`: the entry
        /// - `data`: its bytes
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the stream fails
        public void putPlain(String name, byte[] data) throws IOException {
            stored(zip, name, data);
        }

        /// Encrypts an entry held in memory.
        ///
        /// #### Parameters
        ///
        /// - `name`: the entry
        /// - `data`: its bytes
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the stream fails
        public void put(String name, byte[] data) throws IOException {
            put(name, new BytesSource(data), 6);
        }

        private static final class BytesSource implements Source {
            private final byte[] data;

            BytesSource(byte[] data) {
                this.data = data;
            }

            @Override
            public InputStream open() {
                return new ByteArrayInputStream(data);
            }
        }

        /// Encrypts a streamed entry, a buffer at a time.
        ///
        /// #### Parameters
        ///
        /// - `name`: the entry
        /// - `source`: its bytes, opened twice
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the source cannot be read, or reads differently the second time
        public void put(String name, Source source) throws IOException {
            // a movie or sound is compressed already: deflate only frames it
            put(name, source, 1);
        }

        private void put(String name, Source source, int level) throws IOException {
            byte[] iv = SecureRandom.bytes(16);
            long[] size = new long[1];
            OdfCbcStreams.Encrypting measured = run(source, null, iv, level, size); //NOPMD CloseResource - its close() is a no-op; finish() ended it
            ZipEntry e = new ZipEntry(name);
            e.setMethod(ZipArchiveOutputStream.STORED);
            e.setSize(measured.count());
            e.setCompressedSize(measured.count());
            e.setCrc(measured.crc());
            zip.putNextEntry(e);
            OdfCbcStreams.Encrypting written = run(source, zip, iv, level, size); //NOPMD CloseResource - its close() is a no-op; the ZIP stays open
            zip.closeEntry();
            if (written.count() != measured.count() || written.crc() != measured.crc()) {
                throw new IOException("The entry " + name + " changed while it was saved");
            }
            entries.add(new String[] {name, Long.toString(size[0]), b64(iv), b64(measured.checksum())});
        }

        private OdfCbcStreams.Encrypting run(Source source, OutputStream out, byte[] iv, int level, long[] size)
                throws IOException {
            OdfCbcStreams.Encrypting c = new OdfCbcStreams.Encrypting(key, iv, out);
            DeflaterOutputStream d = new DeflaterOutputStream(c, new Deflater(level, true)); //NOPMD CloseResource - finished, not closed: closing would end the ZIP it writes into
            InputStream in = source.open();
            long total = 0;
            try {
                byte[] b = new byte[65536];
                for (int n = in.read(b); n > 0; n = in.read(b)) {
                    d.write(b, 0, n);
                    total += n;
                }
            } finally {
                in.close();
            }
            d.finish();
            c.finish();
            size[0] = total;
            return c;
        }

        /// Writes the manifest, which names every encrypted entry with its parameters, and
        /// ends the package.
        ///
        /// #### Parameters
        ///
        /// - `plainManifest`: the manifest of the unencrypted package, for the media types
        ///
        /// #### Throws
        ///
        /// - `IOException`: when the stream fails
        public void finish(byte[] plainManifest) throws IOException {
            Map<String, String> types = mediaTypes(plainManifest);
            String root = types.get("/");
            StringBuilder m = new StringBuilder();
            m.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<manifest:manifest xmlns:manifest=")
                    .append("\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\" manifest:version=\"1.2\">\n")
                    .append(" <manifest:file-entry manifest:full-path=\"/\" manifest:version=\"1.2\"")
                    .append(" manifest:media-type=\"").append(root == null ? "" : xml(root)).append("\"/>\n");
            for (String[] e : entries) {
                String type = types.get(e[0]);
                m.append(" <manifest:file-entry manifest:full-path=\"").append(xml(e[0]))
                        .append("\" manifest:media-type=\"").append(type == null ? "" : xml(type))
                        .append("\" manifest:size=\"").append(e[1]).append("\">\n")
                        .append("  <manifest:encryption-data manifest:checksum-type=\"").append(SHA256_1K)
                        .append("\" manifest:checksum=\"").append(e[3]).append("\">\n")
                        .append("   <manifest:algorithm manifest:algorithm-name=\"").append(AES256)
                        .append("\" manifest:initialisation-vector=\"").append(e[2]).append("\"/>\n")
                        .append("   <manifest:start-key-generation manifest:start-key-generation-name=\"")
                        .append(SHA256_START).append("\" manifest:key-size=\"32\"/>\n")
                        .append("   <manifest:key-derivation manifest:key-derivation-name=\"PBKDF2\"")
                        .append(" manifest:key-size=\"32\" manifest:iteration-count=\"").append(ITERATIONS)
                        .append("\" manifest:salt=\"").append(b64(salt)).append("\"/>\n")
                        .append("  </manifest:encryption-data>\n </manifest:file-entry>\n");
            }
            m.append("</manifest:manifest>\n");
            zip.putNextEntry(new ZipEntry(MANIFEST));
            byte[] b = StringUtil.getBytes(m.toString());
            zip.write(b, 0, b.length);
            zip.closeEntry();
            zip.finish();
        }
    }

    // `left` holds the bytes the parts may still unpack to, all of them together
    @SuppressWarnings("PMD.ExcessiveParameterList")
    private static byte[] decryptPart(byte[] enc, String password, String data, String algorithm,
            String startKey, String derivation, DerivedKeys keys, boolean corruptSha1, long[] left) throws IOException {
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
        byte[] key = deriveKey(password, mode, keySize, startKey, derivation, keys, corruptSha1);
        byte[] iv = unb64(OoxmlCrypto.attr(algorithm, "initialisation-vector"));
        if (mode == MODE_GCM) {
            // XML Encryption 1.1 gives AES-GCM a 96 bit IV and LibreOffice writes one. The iOS
            // GCM refuses any other length for sealing too, so gcmOpen's probe would throw a
            // CryptoException out of the reader instead of reporting damage.
            if (iv.length != 12) {
                throw new IOException("The encrypted document is damaged");
            }
            // The cipher text starts with the IV (XML Encryption 1.1), as LibreOffice writes
            // it; packages that hold the bare cipher text are still accepted.
            byte[] plain = null;
            if (enc.length >= iv.length + 16 && startsWith(enc, iv)) {
                byte[] body = new byte[enc.length - iv.length];
                System.arraycopy(enc, iv.length, body, 0, body.length);
                plain = gcmOpen(key, iv, body);
            }
            if (plain == null) {
                plain = gcmOpen(key, iv, enc);
            }
            if (plain == null) {
                throw new EncryptedFileException("The password is incorrect", true);
            }
            return inflateIfDeflated(plain, left);
        }
        byte[] deflated;
        if (mode == MODE_BLOWFISH) {
            if (iv.length != 8) {
                throw new IOException("The encrypted document is damaged");
            }
            deflated = new Blowfish(key).cfbDecrypt(iv, enc);
        } else {
            if (iv.length != 16 || enc.length == 0 || enc.length % 16 != 0) {
                throw new IOException("The encrypted document is damaged");
            }
            byte[] padded = Aes.cbcDecrypt(key, iv, enc);
            int padLen = padded[padded.length - 1] & 0xff;
            // checked before the checksum, which is no padding oracle: the file is offline,
            // and both failures report the same wrong password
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
            actual = corruptSha1 ? corruptedSha1(first1k(deflated)) : Hash.sha1(first1k(deflated));
        } else {
            throw new IOException("This document uses a checksum that is not supported (" + type + ")");
        }
        if (!Hmac.constantTimeEquals(actual, expected)) {
            throw new EncryptedFileException("The password is incorrect", true);
        }
        return inflate(deflated, left);
    }

    // the key a part is encrypted with, derived once per salt and parameters
    @SuppressWarnings("PMD.ExcessiveParameterList")
    private static byte[] deriveKey(String password, int mode, int size, String startKey, String derivation,
            DerivedKeys keys, boolean corruptSha1) throws IOException {
        int keySize = size;
        String kdf = OoxmlCrypto.attr(derivation, "key-derivation-name");
        boolean argon = ARGON2ID_LO.equals(kdf) || ARGON2ID.equals(kdf);
        if (!argon && !"PBKDF2".equals(kdf) && !PBKDF2_URN.equals(kdf)) {
            throw new IOException("This document uses a key derivation that is not supported (" + kdf + ")");
        }
        int declared = parse(OoxmlCrypto.attr(derivation, "key-size"));
        if (declared < 1 && OoxmlCrypto.attr(derivation, "key-size") != null) {
            throw new IOException("The document's encryption information is damaged");
        }
        if (mode == MODE_BLOWFISH && declared > 0 && declared <= 56) {
            keySize = declared;
        }
        String start = startKey == null ? null : OoxmlCrypto.attr(startKey, "start-key-generation-name");
        byte[] pw = StringUtil.getBytes(password);
        byte[] startHash;
        if (sha1Start(startKey)) {
            startHash = corruptSha1 ? corruptedSha1(pw) : Hash.sha1(pw);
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
            cacheKey = saltText + "/" + iterations + "/" + keySize + "/" + start + (corruptSha1 ? "/c" : "");
        }
        byte[] key = keys.map.get(cacheKey);
        if (key == null) {
            // Older packages salt every part apart, so a key per part is normal. What is capped
            // is the work all of them take together: a package of many images at LibreOffice's
            // 1024 iterations opens, one asking for hundreds of costly keys is refused.
            if (argon) {
                keys.argonWork += (long) iterations * memory;
            } else {
                keys.pbkdf2Work += iterations;
            }
            if (keys.argonWork > MAX_ARGON_WORK_TOTAL || keys.pbkdf2Work > MAX_PBKDF2_WORK_TOTAL) {
                throw new IOException("The document asks for too many encryption keys");
            }
            byte[] salt = unb64(saltText);
            if (argon) {
                if (salt.length < 8) {
                    throw new IOException("The document's encryption parameters are not supported");
                }
                key = Argon2.argon2id(startHash, salt, iterations, memory, lanes, keySize);
            } else {
                key = Pbkdf2.hmacSha1(startHash, salt, iterations, keySize);
            }
            keys.map.put(cacheKey, key);
        }
        return key;
    }

    /// GCM parts are authenticated, so after the tag matched the only question is whether the
    /// writer deflated the part first, which a stored inner package (starting `PK`) did not.
    private static boolean sha1Start(String startKey) {
        String start = startKey == null ? null : OoxmlCrypto.attr(startKey, "start-key-generation-name");
        return start == null || "SHA1".equals(start) || "http://www.w3.org/2000/09/xmldsig#sha1".equals(start);
    }

    /// The broken SHA-1 differs from SHA-1 only for these lengths: its padding check let the
    /// 0x80 marker and the length share a block one byte too late, so it pads a whole extra
    /// block.
    static boolean sha1Affected(int length) {
        int r = length % 64;
        return r >= 52 && r <= 55;
    }

    /// The SHA-1 of old OpenOffice.org builds: correct except that a message of 52 to 55 bytes
    /// (mod 64) gets its length in a block of its own, after a block of zero padding.
    static byte[] corruptedSha1(byte[] m) {
        if (!sha1Affected(m.length)) {
            return Hash.sha1(m);
        }
        int total = (m.length / 64 + 2) * 64;
        byte[] b = new byte[total];
        System.arraycopy(m, 0, b, 0, m.length);
        b[m.length] = (byte) 0x80;
        long bits = 8L * m.length;
        for (int i = 0; i < 8; i++) {
            b[total - 1 - i] = (byte) (bits >> (8 * i));
        }
        int[] h = {0x67452301, 0xEFCDAB89, 0x98BADCFE, 0x10325476, 0xC3D2E1F0};
        int[] w = new int[80];
        for (int o = 0; o < total; o += 64) {
            for (int t = 0; t < 16; t++) {
                int q = o + 4 * t;
                w[t] = ((b[q] & 0xff) << 24) | ((b[q + 1] & 0xff) << 16) | ((b[q + 2] & 0xff) << 8) | (b[q + 3] & 0xff);
            }
            for (int t = 16; t < 80; t++) {
                int x = w[t - 3] ^ w[t - 8] ^ w[t - 14] ^ w[t - 16];
                w[t] = (x << 1) | (x >>> 31);
            }
            int a = h[0];
            int bb = h[1];
            int c = h[2];
            int d = h[3];
            int e = h[4];
            for (int t = 0; t < 80; t++) {
                int f;
                int k;
                if (t < 20) {
                    f = (bb & c) | (~bb & d);
                    k = 0x5A827999;
                } else if (t < 40) {
                    f = bb ^ c ^ d;
                    k = 0x6ED9EBA1;
                } else if (t < 60) {
                    f = (bb & c) | (bb & d) | (c & d);
                    k = 0x8F1BBCDC;
                } else {
                    f = bb ^ c ^ d;
                    k = 0xCA62C1D6;
                }
                int tmp = ((a << 5) | (a >>> 27)) + f + e + k + w[t];
                e = d;
                d = c;
                c = (bb << 30) | (bb >>> 2);
                bb = a;
                a = tmp;
            }
            h[0] += a;
            h[1] += bb;
            h[2] += c;
            h[3] += d;
            h[4] += e;
        }
        byte[] out = new byte[20];
        for (int i = 0; i < 20; i++) {
            out[i] = (byte) (h[i / 4] >> (24 - 8 * (i % 4)));
        }
        return out;
    }

    private static byte[] inflateIfDeflated(byte[] plain, long[] left) throws IOException {
        if (plain.length >= 4 && plain[0] == 'P' && plain[1] == 'K' && plain[2] == 3 && plain[3] == 4) {
            return plain;
        }
        return inflate(plain, left);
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

    // What the encrypted parts of one package may unpack to together, in one element that counts
    // down. They were bounded as a package before, but compress only once they are decrypted.
    private static long[] budget(Map<String, byte[]> parts) {
        long packed = 0;
        for (byte[] b : parts.values()) {
            packed += b.length;
        }
        return new long[] {Math.max(ZipParts.MAX_TOTAL, Math.min(ZipParts.MAX_SCALED, packed * ZipParts.MAX_RATIO))};
    }

    private static byte[] inflate(byte[] b, long[] left) throws IOException {
        InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(b), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            left[0] -= n;
            if (left[0] < 0) {
                throw new IOException("The document unpacks to more than it may");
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
        int from;
        for (int open = entryTag(m, 0); open >= 0; open = from) {
            from = entryTag(m, open + 1);
            String el = OoxmlCrypto.element(m.substring(open, from < 0 ? m.length() : from), "file-entry");
            if (el == null) {
                continue;
            }
            String path = OoxmlCrypto.attr(el, "full-path");
            String type = OoxmlCrypto.attr(el, "media-type");
            if (path != null && type != null) {
                r.put(unxml(path), unxml(type));
            }
        }
        return r;
    }

    // where the next file-entry element starts, with whatever prefix, or -1. Each character is
    // looked at once, however many times the manifest says the name.
    private static int entryTag(String m, int from) {
        for (int lt = m.indexOf('<', from); lt >= 0; lt = m.indexOf('<', lt + 1)) {
            int end = lt + 1;
            while (end < m.length() && "<>/ \t\r\n".indexOf(m.charAt(end)) < 0) {
                end++;
            }
            int name = end - 10;
            if (name > lt && m.startsWith("file-entry", name) && (name == lt + 1 || m.charAt(name - 1) == ':')) {
                return lt;
            }
        }
        return -1;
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

    // an attribute's value with its references read, each once: `&amp;lt;` is `&lt;`
    private static String unxml(String s) {
        if (s == null || s.indexOf('&') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            int end = i + 1;
            // a reference has no other ampersand in it, so none is looked at again
            while (c == '&' && end < s.length() && s.charAt(end) != ';' && s.charAt(end) != '&') {
                end++;
            }
            int read = c == '&' && end < s.length() && s.charAt(end) == ';' ? reference(s.substring(i + 1, end)) : -1;
            if (read < 0) {
                b.append(s, i, end);
                i = end;
                continue;
            }
            if (read > 0xffff) {
                b.append((char) (0xd800 + ((read - 0x10000) >> 10)));
                b.append((char) (0xdc00 + ((read - 0x10000) & 0x3ff)));
            } else {
                b.append((char) read);
            }
            i = end + 1;
        }
        return b.toString();
    }

    private static int reference(String name) {
        if ("amp".equals(name)) {
            return '&';
        }
        if ("lt".equals(name)) {
            return '<';
        }
        if ("gt".equals(name)) {
            return '>';
        }
        if ("quot".equals(name)) {
            return '"';
        }
        if ("apos".equals(name)) {
            return '\'';
        }
        if (name.length() < 2 || name.charAt(0) != '#') {
            return -1;
        }
        try {
            int code = name.charAt(1) == 'x' ? Integer.parseInt(name.substring(2), 16)
                    : Integer.parseInt(name.substring(1));
            return code > 0 && code <= 0x10ffff ? code : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /// Opens AES-GCM cipher text through the platform's cipher, or answers null when the tag
    /// does not verify: a wrong password, or a body read at the wrong offset.
    ///
    /// #### Throws
    ///
    /// - `CryptoException`: when the platform has no AES-GCM at all, which must not read as a
    ///   wrong password
    private static byte[] gcmOpen(byte[] key, byte[] iv, byte[] sealed) {
        SecretKey k = new SecretKey("AES", key);
        try {
            return Cipher.aesDecrypt(Cipher.AES_GCM, k, iv, null, sealed);
        } catch (CryptoException failed) {
            // a platform that cannot seal cannot open either; the output is discarded
            Cipher.aesEncrypt(Cipher.AES_GCM, k, iv, null, new byte[1]);
            return null;
        }
    }
}
