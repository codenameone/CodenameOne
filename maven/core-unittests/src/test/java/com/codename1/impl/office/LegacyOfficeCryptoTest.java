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
package com.codename1.impl.office;

import com.codename1.io.EncryptedFileException;
import com.codename1.junit.UITestBase;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.ShapeElement;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// ODF wholesome (AES-256-GCM, Argon2id) and Blowfish encryption, and the RC4 encryption of the
/// 97-2003 binary formats. The fixtures under `office-crypto` were made by an independent
/// producer written from MS-OFFCRYPTO, MS-DOC, MS-XLS, MS-PPT, ODF 1.2 and LibreOffice's
/// wholesome encryption (Python with argon2-cffi, pyca/cryptography and pycryptodome), all with
/// the password `Secret-1`. Every RC4 fixture was also decrypted by msoffcrypto-tool and
/// compared with the plain streams before it was committed. The Blowfish fixtures were then
/// re-encrypted with the JDK's `Blowfish/CFB/NoPadding` (64 bit CFB, which is what
/// OpenOffice.org wrote; the first producer had used 8 bit CFB, so a real OpenOffice.org
/// document never opened). `blowfish-sha1-corrupted.odt` takes the 52 character password of
/// LibreOffice's tdf#114939 tests, hashed with the broken SHA-1 that old builds used.
class LegacyOfficeCryptoTest extends UITestBase {
    private static final String PW = "Secret-1";

    private static byte[] fixture(String name) throws IOException {
        InputStream in = LegacyOfficeCryptoTest.class.getResourceAsStream("/office-crypto/" + name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            out.write(buf, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    private static Document doc(String name, Document.Format f, String pw) throws IOException {
        return Document.read(new ByteArrayInputStream(fixture(name)), f, pw);
    }

    private static void assertPasswordChecked(Executable none, Executable wrong) {
        assertFalse(assertThrows(EncryptedFileException.class, none).isWrongPassword());
        assertTrue(assertThrows(EncryptedFileException.class, wrong).isWrongPassword());
    }

    @Test
    void readsLibreOfficeWholesomeEncryption() throws IOException {
        assertTrue(OdfCrypto.isEncrypted(fixture("wholesome.odt")));
        assertTrue(doc("wholesome.odt", Document.Format.ODT, PW).plainText().indexOf("Wholesome AES-GCM text") >= 0);
        assertPasswordChecked(() -> doc("wholesome.odt", Document.Format.ODT, null),
                () -> doc("wholesome.odt", Document.Format.ODT, "secret-1"));
    }

    @Test
    void writesWholesomeEncryptionByDefault() throws IOException {
        byte[] plain = OdfCrypto.decrypt(fixture("wholesome.odt"), PW);
        byte[] enc = OdfCrypto.encrypt(plain, PW);
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(enc), "test");
        String manifest = new String(parts.get("META-INF/manifest.xml"), StandardCharsets.UTF_8);
        assertTrue(manifest.indexOf("http://www.w3.org/2009/xmlenc11#aes256-gcm") > 0, manifest);
        assertTrue(manifest.indexOf("manifest:argon2id\"") > 0, manifest);
        assertTrue(manifest.indexOf("loext:argon2-memory=\"65536\"") > 0, manifest);
        assertFalse(parts.containsKey("content.xml"));
        assertEquals("application/vnd.oasis.opendocument.text",
                new String(parts.get("mimetype"), StandardCharsets.UTF_8));
        Document d = Document.read(new ByteArrayInputStream(enc), Document.Format.ODT, PW);
        assertTrue(d.plainText().indexOf("Wholesome AES-GCM text") >= 0);
        assertTrue(assertThrows(EncryptedFileException.class, () -> OdfCrypto.decrypt(enc, "nope")).isWrongPassword());
    }

    @Test
    void stillReadsTheCbcScheme() throws IOException {
        byte[] plain = OdfCrypto.decrypt(fixture("wholesome.odt"), PW);
        byte[] cbc = OdfCrypto.encrypt(plain, PW, new byte[16], 1000);
        assertTrue(new String(ZipParts.read(new ByteArrayInputStream(cbc), "t").get("META-INF/manifest.xml"),
                StandardCharsets.UTF_8).indexOf("aes256-cbc") > 0);
        assertTrue(Document.read(new ByteArrayInputStream(cbc), Document.Format.ODT, PW).plainText()
                .indexOf("Wholesome AES-GCM text") >= 0);
    }

    // Older packages salt every part apart, so one with many pictures asks for a key per
    // picture. A cap of 256 keys refused such a document outright; the cap is on the work now.
    @Test
    void opensAPackageWithAKeyForEachOfManyParts() throws IOException {
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(
                OdfCrypto.decrypt(fixture("wholesome.odt"), PW)), "t");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        com.codename1.io.zip.ZipArchiveOutputStream zip = new com.codename1.io.zip.ZipArchiveOutputStream(out);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            zip.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
            zip.write(e.getValue(), 0, e.getValue().length);
            zip.closeEntry();
        }
        for (int i = 0; i < 300; i++) {
            byte[] b = ("picture " + i).getBytes(StandardCharsets.UTF_8);
            zip.putNextEntry(new java.util.zip.ZipEntry("Pictures/p" + i + ".png"));
            zip.write(b, 0, b.length);
            zip.closeEntry();
        }
        zip.close();
        byte[] enc = OdfCrypto.encrypt(out.toByteArray(), PW, null, 1024);
        Map<String, byte[]> opened = ZipParts.read(new ByteArrayInputStream(OdfCrypto.decrypt(enc, PW)), "t");
        assertEquals("picture 299", new String(opened.get("Pictures/p299.png"), StandardCharsets.UTF_8));
        assertTrue(Document.read(new ByteArrayInputStream(enc), Document.Format.ODT, PW).plainText()
                .indexOf("Wholesome AES-GCM text") >= 0);
    }

    // A platform without AES-GCM said "The password is incorrect" for a document whose
    // password was right; the user would have retyped it forever.
    @Test
    void aPlatformWithoutTheCipherIsNotAWrongPassword() throws IOException {
        final byte[] enc = fixture("wholesome.odt");
        com.codename1.testing.TestCodenameOneImplementation impl =
                com.codename1.testing.TestCodenameOneImplementation.getInstance();
        impl.setAesUnsupported(true);
        try {
            assertThrows(com.codename1.security.CryptoException.class, () -> OdfCrypto.decrypt(enc, PW));
        } finally {
            impl.setAesUnsupported(false);
        }
        assertTrue(assertThrows(EncryptedFileException.class, () -> OdfCrypto.decrypt(enc, "nope")).isWrongPassword());
    }

    private static final String LONG_PW = "1012345678901234567890123456789012345678901234567890";

    @Test
    void readsBlowfishWrittenWithTheCorruptedSha1() throws IOException {
        assertTrue(doc("blowfish-sha1-corrupted.odt", Document.Format.ODT, LONG_PW).plainText()
                .indexOf("OpenOffice Blowfish text") >= 0);
        assertPasswordChecked(() -> doc("blowfish-sha1-corrupted.odt", Document.Format.ODT, null),
                () -> doc("blowfish-sha1-corrupted.odt", Document.Format.ODT, LONG_PW + "1"));
    }

    @Test
    void corruptedSha1DiffersOnlyForItsLengths() {
        for (int n = 0; n < 140; n++) {
            byte[] m = new byte[n];
            boolean same = java.util.Arrays.equals(com.codename1.security.Hash.sha1(m), OdfCrypto.corruptedSha1(m));
            assertEquals(!OdfCrypto.sha1Affected(n), same, "length " + n);
        }
    }

    @Test
    void readsOpenOfficeBlowfish() throws IOException {
        assertTrue(doc("blowfish.odt", Document.Format.ODT, PW).plainText().indexOf("OpenOffice Blowfish text") >= 0);
        assertPasswordChecked(() -> doc("blowfish.odt", Document.Format.ODT, null),
                () -> doc("blowfish.odt", Document.Format.ODT, "Secret-2"));
    }

    @Test
    void readsRc4Doc() throws IOException {
        for (String name : new String[] {"rc4.doc", "rc4-cryptoapi.doc"}) {
            assertTrue(doc(name, Document.Format.DOC, PW).plainText().indexOf("Legacy RC4 secret text") >= 0, name);
            assertPasswordChecked(() -> doc(name, Document.Format.DOC, null),
                    () -> doc(name, Document.Format.DOC, "Secret-2"));
        }
    }

    private static Workbook xls(String name, String pw) throws IOException {
        return Workbook.read(new ByteArrayInputStream(fixture(name)), Workbook.Format.XLS, pw);
    }

    @Test
    void readsRc4Xls() throws IOException {
        for (String name : new String[] {"rc4.xls", "rc4-cryptoapi.xls"}) {
            Workbook b = xls(name, PW);
            assertEquals(2, b.getSheetCount());
            Sheet s = b.getSheet(0);
            assertEquals("Prices", s.getName());
            assertEquals("Other", b.getSheet(1).getName());
            assertEquals("Apple", s.getCellValue(1, 0));
            assertEquals(1.25, ((Number) s.getCellValue(1, 1)).doubleValue(), 1e-9);
            assertEquals(-12345678.0, ((Number) s.getCellValue(6, 0)).doubleValue(), 1e-9);
            assertPasswordChecked(() -> xls(name, null), () -> xls(name, "Secret-2"));
        }
    }

    private static Presentation ppt(String pw) throws IOException {
        return Presentation.read(new ByteArrayInputStream(fixture("rc4-cryptoapi.ppt")), Presentation.Format.PPT, pw);
    }

    @Test
    void readsRc4CryptoApiPpt() throws IOException {
        Presentation p = ppt(PW);
        assertEquals(2, p.slides.size());
        Object title = p.slides.get(0).elements.get(0);
        assertTrue(title instanceof ShapeElement);
        assertEquals("Hello World", ((ShapeElement) title).text.plainText().trim());
        assertPasswordChecked(() -> ppt(null), () -> ppt("Secret-2"));
    }

    @Test
    void keepsThePicturesOfAnEncryptedPpt() throws IOException {
        // the fixture's Pictures stream is encrypted piece by piece, each from block 0 (MS-PPT 2.3.7)
        Presentation p = ppt(PW);
        com.codename1.presentation.PictureElement pic = null;
        for (int i = 0; i < p.slides.size() && pic == null; i++) {
            for (Object e : p.slides.get(i).elements) {
                if (e instanceof com.codename1.presentation.PictureElement) {
                    pic = (com.codename1.presentation.PictureElement) e;
                }
            }
        }
        assertTrue(pic != null, "the picture survives decryption");
        assertEquals("image/png", pic.picture.mimeType);
        byte[] d = pic.picture.data();
        assertTrue(d.length > 8 && (d[0] & 0xff) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G', "a PNG");
    }

    @Test
    void readsXorObfuscatedDoc() throws IOException {
        assertTrue(doc("xor.doc", Document.Format.DOC, PW).plainText().indexOf("Legacy RC4 secret text") >= 0);
        assertPasswordChecked(() -> doc("xor.doc", Document.Format.DOC, null),
                () -> doc("xor.doc", Document.Format.DOC, "Secret-2"));
    }

    @Test
    void readsXorObfuscatedXls() throws IOException {
        Workbook b = xls("xor.xls", PW);
        assertEquals(2, b.getSheetCount());
        assertEquals("Prices", b.getSheet(0).getName());
        assertEquals("Apple", b.getSheet(0).getCellValue(1, 0));
        assertEquals(-12345678.0, ((Number) b.getSheet(0).getCellValue(6, 0)).doubleValue(), 1e-9);
        assertPasswordChecked(() -> xls("xor.xls", null), () -> xls("xor.xls", "Secret-2"));
    }
}
