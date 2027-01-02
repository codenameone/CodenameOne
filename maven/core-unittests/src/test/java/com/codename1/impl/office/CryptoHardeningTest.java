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
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Hostile encryption parameters: each must end in an `IOException`, and a password must be
/// checked before any decrypted byte is handed out.
class CryptoHardeningTest extends UITestBase {
    private static final String PW = "Secret-1";

    // A media entry under 1040 bytes was decrypted and handed to the inflater before its
    // manifest checksum was compared: the first chunk was released unchecked and the
    // comparison ran only on the following read, at the end of the stream.
    @Test
    void smallEntryIsCheckedBeforeItsBytesAreReturned() throws IOException {
        byte[] key = new byte[32];
        byte[] iv = new byte[16];
        ByteArrayOutputStream enc = new ByteArrayOutputStream();
        OdfCbcStreams.Encrypting e = new OdfCbcStreams.Encrypting(key, iv, enc);
        byte[] data = new byte[100];
        e.write(data, 0, data.length);
        e.finish();
        byte[] wrongChecksum = new byte[32];
        final InputStream in = new OdfCbcStreams.Decrypting(new ByteArrayInputStream(enc.toByteArray()), key,
                iv, wrongChecksum);
        EncryptedFileException wrong = assertThrows(EncryptedFileException.class, () -> in.read(new byte[200]));
        assertTrue(wrong.isWrongPassword());
    }

    // The early finish above must not change what any length decrypts to, around the chunk
    // boundary included.
    @Test
    void entriesOfEveryLengthRoundTrip() throws IOException {
        byte[] key = new byte[32];
        byte[] iv = new byte[16];
        for (int len : new int[] {0, 1, 15, 16, 100, 1023, 1024, 1040, 65519, 65520, 65535, 65536, 200000}) {
            byte[] data = new byte[len];
            for (int i = 0; i < len; i++) {
                data[i] = (byte) (i * 31 + 7);
            }
            ByteArrayOutputStream enc = new ByteArrayOutputStream();
            OdfCbcStreams.Encrypting e = new OdfCbcStreams.Encrypting(key, iv, enc);
            e.write(data, 0, data.length);
            e.finish();
            InputStream in = new OdfCbcStreams.Decrypting(new ByteArrayInputStream(enc.toByteArray()), key, iv,
                    e.checksum());
            assertArrayEquals(data, PackageCrypto.readAll(in), "length " + len);
        }
    }

    // XML Encryption 1.1 gives AES-GCM a 96 bit IV, and the iOS GCM refuses any other length
    // in both directions, so gcmOpen's probe threw a CryptoException (a RuntimeException) out
    // of the reader. Any other length is damage.
    @Test
    void gcmIvOtherThan96BitsIsDamage() throws IOException {
        byte[] odt = rewriteManifest(fixture("libreoffice/wholesome.odt"), "initialisation-vector=\"[^\"]*\"",
                "initialisation-vector=\"" + Base64.getEncoder().encodeToString(new byte[16]) + "\"");
        IOException e = assertThrows(IOException.class, () -> OdfCrypto.decrypt(odt, PW));
        assertFalse(e instanceof EncryptedFileException, e.toString());
    }

    @Test
    void agileParametersFromTheFileNeverThrowRuntimeExceptions() throws IOException {
        String[][] mutations = {
            {"keyBits=\"[0-9]+\"", "keyBits=\"0\""},
            {"keyBits=\"[0-9]+\"", "keyBits=\"255\""},
            {"keyBits=\"[0-9]+\"", "keyBits=\"2147483647\""},
            {"saltSize=\"[0-9]+\"", "saltSize=\"-1\""},
            {"spinCount=\"[0-9]+\"", "spinCount=\"-1\""},
            {"spinCount=\"[0-9]+\"", "spinCount=\"2147483648\""},
            {"spinCount=\"[0-9]+\"", "spinCount=\"2147483647\""},
            {"saltValue=\"[^\"]*\"", "saltValue=\"\""},
            {"encryptedKeyValue=\"[^\"]*\"", "encryptedKeyValue=\"" + b64(15) + "\""},
            {"encryptedKeyValue=\"[^\"]*\"", "encryptedKeyValue=\"" + b64(16) + "\""},
            {"encryptedHmacKey=\"[^\"]*\"", "encryptedHmacKey=\"" + b64(16) + "\""},
            {"encryptedHmacValue=\"[^\"]*\"", "encryptedHmacValue=\"" + b64(16) + "\""},
            {"hashAlgorithm=\"[^\"]*\"", ""},
            {"hashAlgorithm=\"[^\"]*\"", "hashAlgorithm=\"MD5\""},
            {"encryptedVerifierHashValue=\"[^\"]*\"", "encryptedVerifierHashValue=\"!!!\""},
        };
        byte[] info = fixture("agile-EncryptionInfo.bin");
        byte[] pkg = fixture("agile-EncryptedPackage.bin");
        String xml = new String(info, 8, info.length - 8, StandardCharsets.UTF_8);
        for (String[] m : mutations) {
            byte[] x = xml.replaceAll(m[0], m[1]).getBytes(StandardCharsets.UTF_8);
            byte[] mutated = new byte[8 + x.length];
            System.arraycopy(info, 0, mutated, 0, 8);
            System.arraycopy(x, 0, mutated, 8, x.length);
            Map<String, byte[]> s = new LinkedHashMap<String, byte[]>();
            s.put("EncryptionInfo", mutated);
            s.put("EncryptedPackage", pkg);
            final byte[] file = CompoundFileWriter.write(s);
            onlyIoException(m[1], () -> OoxmlCrypto.decrypt(file, PW));
        }
    }

    @Test
    void odfParametersFromTheFileNeverThrowRuntimeExceptions() throws IOException {
        String[][] mutations = {
            {"salt=\"[^\"]*\"", "salt=\"\""},
            {"initialisation-vector=\"[^\"]*\"", "initialisation-vector=\"\""},
            {"key-size=\"[^\"]*\"", "key-size=\"0\""},
            // Argon2 keeps its count under a name of its own
            {"(argon2-iterations|iteration-count)=\"[^\"]*\"", "$1=\"-5\""},
            {"checksum=\"[^\"]*\"", "checksum=\"\""},
        };
        for (String name : new String[] {"odf.odt", "libreoffice/wholesome.odt"}) {
            byte[] odt = fixture(name);
            for (String[] m : mutations) {
                if (m[0].startsWith("checksum") && name.startsWith("libreoffice")) {
                    // encrypted with a check of its own (GCM), and so written without a checksum
                    continue;
                }
                final byte[] file = rewriteManifest(odt, m[0], m[1]);
                onlyIoException(name + " " + m[1], () -> OdfCrypto.decrypt(file, PW));
            }
        }
    }

    private interface Call {
        void run() throws Exception;
    }

    // a refusal, and not a file read as if nothing were wrong with it
    private static void onlyIoException(String what, Call c) {
        assertThrows(IOException.class, c::run, what);
    }

    private static String b64(int n) {
        return Base64.getEncoder().encodeToString(new byte[n]);
    }

    private static byte[] rewriteManifest(byte[] zip, String regex, String replacement) throws IOException {
        // LibreOffice stores entries with a data descriptor, which ZipInputStream refuses;
        // ZipFile reads the central directory instead
        File tmp = File.createTempFile("cn1-crypto", ".zip");
        Files.write(tmp.toPath(), zip);
        ZipFile in = new ZipFile(tmp);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ZipOutputStream out = new ZipOutputStream(bytes);
        for (Enumeration<? extends ZipEntry> en = in.entries(); en.hasMoreElements();) {
            ZipEntry e = en.nextElement();
            InputStream ein = in.getInputStream(e);
            byte[] data = PackageCrypto.readAll(ein);
            ein.close();
            if ("META-INF/manifest.xml".equals(e.getName())) {
                data = new String(data, StandardCharsets.UTF_8).replaceAll(regex, replacement)
                        .getBytes(StandardCharsets.UTF_8);
            }
            ZipEntry n = new ZipEntry(e.getName());
            if ("mimetype".equals(e.getName())) {
                CRC32 crc = new CRC32();
                crc.update(data);
                n.setMethod(ZipEntry.STORED);
                n.setSize(data.length);
                n.setCrc(crc.getValue());
            }
            out.putNextEntry(n);
            out.write(data);
            out.closeEntry();
        }
        out.close();
        in.close();
        tmp.delete();
        return bytes.toByteArray();
    }

    private static byte[] fixture(String name) throws IOException {
        return PackageCrypto.readAll(CryptoHardeningTest.class.getResourceAsStream("/office-crypto/" + name));
    }
}
