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
import com.codename1.security.Aes;
import com.codename1.security.Hash;
import com.codename1.security.Pbkdf2;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Password encryption of Office Open XML and OpenDocument packages. The fixtures under
/// `office-crypto` come from outside this code: the Agile and
/// Standard Encryption streams and `odf.odt` were written by an independent implementation of
/// MS-OFFCRYPTO and of ODF 1.2 manifest encryption (Python, hashlib and cryptography), all with
/// the password `Secret-1`.
class OfficeCryptoTest extends UITestBase {
    private static final String PW = "Secret-1";

    @Test
    void pbkdf2HmacSha1MatchesRfc6070() {
        assertEquals("4b007901b765489abead49d926f721d065a429c1",
                Hash.toHex(Pbkdf2.hmacSha1(bytes("password"), bytes("salt"), 4096, 20)));
        assertEquals("0c60c80f961f0e71f3a9b524af6012062fe037a6",
                Hash.toHex(Pbkdf2.hmacSha1(bytes("password"), bytes("salt"), 1, 20)));
    }

    @Test
    void aesEcbMatchesFips197() {
        byte[] key = Hash.fromHex("000102030405060708090a0b0c0d0e0f");
        byte[] pt = Hash.fromHex("00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff");
        byte[] ct = Aes.ecbEncrypt(key, pt);
        assertEquals("69c4e0d86a7b0430d8cdb78070b4c55a69c4e0d86a7b0430d8cdb78070b4c55a", Hash.toHex(ct));
        assertArrayEquals(pt, Aes.ecbDecrypt(key, ct));
    }

    /// MS-OFFCRYPTO 2.3.4.11: H0 = SHA-512(salt + UTF-16LE password), then 100000 rounds of
    /// SHA-512(LE32 round + previous). The expected value was computed with Python's hashlib.
    @Test
    void agilePasswordHashKnownAnswer() {
        assertEquals("29fdf6c082bdc48ce0735de535f70722f9a19e1ff0854cfe2ca6fb42a30475444fdfd04b4a04f2c0007ad7e4"
                        + "ef701efe76d059c98f3d97d568f40c8d95c41a15",
                Hash.toHex(OoxmlCrypto.spinHash(Hash.SHA512, new byte[16], PW, 100000)));
    }

    @Test
    void readsAgileFromMsoffcryptoTool() throws IOException {
        byte[] file = streams("agile");
        assertTrue(OoxmlCrypto.isEncrypted(file));
        assertEquals("Agile fixture text", text(Document.read(new ByteArrayInputStream(file),
                Document.Format.DOCX, PW)));
        EncryptedFileException none = assertThrows(EncryptedFileException.class,
                () -> Document.read(new ByteArrayInputStream(file), Document.Format.DOCX));
        assertFalse(none.isWrongPassword());
        EncryptedFileException wrong = assertThrows(EncryptedFileException.class,
                () -> Document.read(new ByteArrayInputStream(file), Document.Format.DOCX, "nope"));
        assertTrue(wrong.isWrongPassword());
        // a compound file is told apart from Word 97 whatever the caller says it is
        assertEquals("Agile fixture text", text(Document.read(new ByteArrayInputStream(file),
                Document.Format.DOC, PW)));
    }

    @Test
    void readsStandardEncryption() throws IOException {
        Map<String, byte[]> s = new LinkedHashMap<String, byte[]>();
        s.put("EncryptionInfo", resource("standard-EncryptionInfo.bin"));
        s.put("EncryptedPackage", resource("standard-EncryptedPackage.bin"));
        byte[] file = CompoundFileWriter.write(s);
        assertEquals("Standard fixture text", text(Document.read(new ByteArrayInputStream(file),
                Document.Format.DOCX, PW)));
        assertTrue(assertThrows(EncryptedFileException.class, () -> Document.read(
                new ByteArrayInputStream(file), Document.Format.DOCX, "Secret-2")).isWrongPassword());
    }

    @Test
    void readsOdfFromTheSpec() throws IOException {
        byte[] file = resource("odf.odt");
        assertTrue(OdfCrypto.isEncrypted(file));
        assertEquals("ODF fixture text", text(Document.read(new ByteArrayInputStream(file),
                Document.Format.ODT, PW)));
        assertTrue(assertThrows(EncryptedFileException.class, () -> Document.read(
                new ByteArrayInputStream(file), Document.Format.ODT, "x")).isWrongPassword());
        assertFalse(assertThrows(EncryptedFileException.class, () -> Document.read(
                new ByteArrayInputStream(file), Document.Format.ODT)).isWrongPassword());
    }

    @Test
    void documentsRoundTripEncrypted() throws IOException {
        Document d = Document.fromString("Round trip text", Document.Format.TEXT);
        for (Document.Format f : new Document.Format[] {Document.Format.DOCX, Document.Format.ODT}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            d.write(out, f, PW);
            byte[] file = out.toByteArray();
            save("our." + f.name().toLowerCase(), file);
            if (f == Document.Format.DOCX) {
                assertTrue(CompoundFile.hasSignature(file));
            } else {
                assertTrue(OdfCrypto.isEncrypted(file));
                assertTrue(new String(file, StandardCharsets.ISO_8859_1).indexOf("Round trip") < 0);
            }
            assertEquals("Round trip text", text(Document.read(new ByteArrayInputStream(file), f, PW)));
            assertThrows(EncryptedFileException.class, () -> Document.read(new ByteArrayInputStream(file), f));
        }
        assertThrows(IOException.class, () -> d.write(new ByteArrayOutputStream(), Document.Format.MARKDOWN, PW));
    }

    @Test
    void workbooksRoundTripEncrypted() throws IOException {
        Workbook w = new Workbook();
        Sheet s = w.addSheet("Data");
        s.setCellValue(0, 0, "Locked cell");
        for (Workbook.Format f : new Workbook.Format[] {Workbook.Format.XLSX, Workbook.Format.ODS}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            w.write(out, f, PW);
            byte[] file = out.toByteArray();
            save("our." + f.name().toLowerCase(), file);
            Workbook back = Workbook.read(new ByteArrayInputStream(file), f, PW);
            assertEquals("Locked cell", back.getSheet(0).getCellValue(0, 0));
            assertThrows(EncryptedFileException.class, () -> Workbook.read(new ByteArrayInputStream(file), f));
        }
        assertEquals(Workbook.Format.XLSX, Workbook.Format.detect("a.bin", CompoundFileWriter.write(
                single("EncryptionInfo", new byte[8]))));
        assertThrows(IOException.class, () -> w.write(new ByteArrayOutputStream(), Workbook.Format.CSV, PW));
    }

    @Test
    void officeDefaultPasswordOpensWithoutAskingAndOthersStillAsk() throws IOException {
        byte[] plain = zipOf("a.txt", new byte[100]);
        byte[] byDefault = OoxmlCrypto.encrypt(plain, "VelvetSweatshop");
        assertArrayEquals(plain, PackageCrypto.unlock(byDefault, null));
        byte[] byUser = OoxmlCrypto.encrypt(plain, PW);
        EncryptedFileException e = assertThrows(EncryptedFileException.class,
                () -> PackageCrypto.unlock(byUser, null));
        assertFalse(e.isWrongPassword());
        assertArrayEquals(plain, PackageCrypto.unlock(byUser, PW));
    }

    @Test
    void tamperedPackageFailsTheIntegrityCheck() throws IOException {
        byte[] plain = zipOf("a.txt", new byte[10000]);
        byte[] file = OoxmlCrypto.encrypt(plain, PW);
        assertArrayEquals(plain, OoxmlCrypto.decrypt(file, PW));
        Map<String, byte[]> s = CompoundFile.read(file);
        byte[] pkg = s.get("EncryptedPackage");
        pkg[pkg.length - 20] ^= 1;
        byte[] bad = CompoundFileWriter.write(s);
        IOException e = assertThrows(IOException.class, () -> OoxmlCrypto.decrypt(bad, PW));
        assertFalse(e instanceof EncryptedFileException);
        assertTrue(s.containsKey("\u0006DataSpaces/DataSpaceMap"));
    }

    @Test
    void compoundFileWriterRoundTripsSmallLargeAndChainedDifat() throws IOException {
        Map<String, byte[]> s = new LinkedHashMap<String, byte[]>();
        s.put("small", pattern(100));
        s.put("empty", new byte[0]);
        s.put("edge", pattern(4096));
        s.put("dir/sub/deep", pattern(70));
        s.put("dir/big", pattern(8 * 1024 * 1024 + 3));
        Map<String, byte[]> back = CompoundFile.read(CompoundFileWriter.write(s));
        for (Map.Entry<String, byte[]> e : s.entrySet()) {
            assertArrayEquals(e.getValue(), back.get(e.getKey()), e.getKey());
        }
    }

    private static Map<String, byte[]> single(String name, byte[] data) {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        m.put(name, data);
        return m;
    }

    private static byte[] zipOf(String name, byte[] data) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(b);
        z.putNextEntry(new java.util.zip.ZipEntry(name));
        z.write(data);
        z.closeEntry();
        z.close();
        return b.toByteArray();
    }

    private static byte[] pattern(int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i * 31 + (i >> 9));
        }
        return b;
    }

    static String text(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.TEXT);
        return new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
    }

    /// Leaves what was written where an outside tool (msoffcrypto-tool) can check it.
    static void save(String name, byte[] data) throws IOException {
        File dir = new File("target/office-crypto-out");
        dir.mkdirs();
        FileOutputStream f = new FileOutputStream(new File(dir, name));
        f.write(data);
        f.close();
    }

    /// The fixture streams of one kind put into a compound file, as Office stores them.
    private static byte[] streams(String kind) throws IOException {
        Map<String, byte[]> s = new LinkedHashMap<String, byte[]>();
        s.put("EncryptionInfo", resource(kind + "-EncryptionInfo.bin"));
        s.put("EncryptedPackage", resource(kind + "-EncryptedPackage.bin"));
        return CompoundFileWriter.write(s);
    }

    private static byte[] resource(String name) throws IOException {
        InputStream in = OfficeCryptoTest.class.getResourceAsStream("/office-crypto/" + name);
        return PackageCrypto.readAll(in);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    // A standard-encryption header shorter than its size field, or with a size near 2^31
    // that wrapped past the bounds check, threw ArrayIndexOutOfBoundsException out of
    // Document.read, which promises IOException; the RC4 header of a legacy file wrapped too.
    @Test
    void aDamagedEncryptionHeaderIsAnIOException() throws IOException {
        byte[] shortInfo = {3, 0, 2, 0, 0, 0, 0, 0, 0, 0};
        byte[] hugeInfo = new byte[100];
        hugeInfo[0] = 3;
        hugeInfo[2] = 2;
        hugeInfo[8] = (byte) 0xE0;
        hugeInfo[9] = (byte) 0xFF;
        hugeInfo[10] = (byte) 0xFF;
        hugeInfo[11] = 0x7F;
        for (byte[] info : new byte[][] {shortInfo, hugeInfo}) {
            Map<String, byte[]> s = new LinkedHashMap<String, byte[]>();
            s.put("EncryptionInfo", info);
            s.put("EncryptedPackage", new byte[64]);
            final byte[] file = CompoundFileWriter.write(s);
            assertThrows(IOException.class, () -> OoxmlCrypto.decrypt(file, PW));
        }
        byte[] rc4 = new byte[100];
        rc4[0] = 3;
        rc4[2] = 2;
        System.arraycopy(hugeInfo, 8, rc4, 8, 4);
        final byte[] header = rc4;
        assertThrows(IOException.class, () -> Rc4Crypto.open(header, 0, header.length, PW));
        rc4[11] = (byte) 0xFF;
        assertThrows(IOException.class, () -> Rc4Crypto.open(header, 0, header.length, PW));
    }
}
