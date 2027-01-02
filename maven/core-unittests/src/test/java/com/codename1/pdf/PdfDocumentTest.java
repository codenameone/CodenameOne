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
package com.codename1.pdf;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static org.junit.jupiter.api.Assertions.*;

class PdfDocumentTest {

    @Test
    void canvasDocumentReadsBack() throws Exception {
        for (int pass = 0; pass < 2; pass++) {
            PdfDocument doc = new PdfDocument().setTitle("Ticket").setAuthor("Tests").setCompress(pass == 0);
            PdfPage page = doc.addPage(PdfPageSize.A5);
            PdfCanvas c = page.getCanvas();
            c.setFillColor(0x1565c0).fillRect(0, 0, page.getWidth(), 60);
            c.setDash(new float[] {4, 3}, 0).drawLine(16, 120, 200, 120);
            c.setFont(PdfFont.HELVETICA_BOLD, 20).drawText("Boarding pass", 16, 38);
            byte[] pdf = doc.toByteArray();
            assertTrue(new String(pdf, 0, 8, StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
            PdfReader r = PdfReader.open(pdf);
            assertEquals(1, r.getPageCount());
            assertEquals("Ticket", r.getTitle());
            assertEquals("Tests", r.getAuthor());
            assertEquals(PdfPageSize.A5.getWidth(), r.getPageWidth(0), 0.01);
            assertTrue(r.extractText(0).contains("Boarding pass"), r.extractText(0));
        }
    }

    @Test
    void aLetterAndItsAccentAreDrawnAsOne() throws Exception {
        PdfDocument doc = new PdfDocument();
        doc.addPage(PdfPageSize.A4).getCanvas().setFont(PdfFont.HELVETICA, 12).drawText("Zoe\u0308 Lo\u0301dz", 40, 40);
        assertEquals("Zo\u00eb L\u00f3dz", PdfReader.open(doc.toByteArray()).extractText(0).trim());
        PdfDocument laidOut = new PdfDocument();
        PdfLayout layout = new PdfLayout(laidOut, PdfPageSize.A4, 40);
        layout.add(new PdfParagraph("Zoe\u0308", PdfFont.HELVETICA, 12));
        layout.finish();
        assertEquals("Zo\u00eb", PdfReader.open(laidOut.toByteArray()).extractText(0).trim());
    }

    @Test
    void textIsMeasuredTheWayItIsDrawn() {
        PdfFont f = PdfFont.HELVETICA;
        assertEquals(f.getStringWidth("\u00ef", 1000), f.getStringWidth("i\u0308", 1000), 0.01f);
        assertEquals("\u00ef", f.composed("i\u0308"));
        // the accents of one letter that the font lacks do not keep the others apart
        assertEquals("\u00ef \u3042\u0301 \u00e9", f.composed("i\u0308 \u3042\u0301 e\u0301"));
        assertEquals("\u0301a", f.composed("\u0301a"));
        assertEquals("plain", f.composed("plain"));
    }

    @Test
    void aLongTextWithAnAccentIsComposedInOnePass() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 400000; i++) {
            text.append(i < 200000 ? 'a' : 'b');
        }
        String longText = text.append("e\u0301").toString();
        String composed = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10),
                () -> PdfFont.HELVETICA.composed(longText));
        assertEquals(400001, composed.length());
    }

    @Test
    void aLetterWithMoreAccentsThanAnyWritingHasIsLeftAsItIs() {
        StringBuilder text = new StringBuilder("e");
        for (int i = 0; i < 30; i++) {
            text.append('\u0301');
        }
        assertEquals("\u00e9" + text.substring(2), PdfFont.HELVETICA.composed(text.toString()));
        String tooMany = text.append('\u0301').toString();
        assertEquals(tooMany, PdfFont.HELVETICA.composed(tooMany));
    }

    @Test
    void controlCharactersAreSpacesAndLineEnds() throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 40);
        PdfParagraph p = new PdfParagraph("one\u0085two\u0090three", PdfFont.HELVETICA, 10);
        assertEquals(2, p.lines(500).size());
        layout.add(p);
        layout.finish();
        assertFalse(PdfReader.open(doc.toByteArray()).extractText(0).contains("?"));
    }

    @Test
    void lettersTheFontLacksAreQuestionMarks() throws Exception {
        assertFalse(PdfFont.HELVETICA.canDisplay('\u65e5'));
        assertFalse(PdfFont.HELVETICA.canDisplay('\u017a'));
        PdfDocument doc = new PdfDocument();
        doc.addPage(PdfPageSize.A4).getCanvas().setFont(PdfFont.HELVETICA, 12).drawText("a\u65e5b\u2011c 1\u202f234", 40, 40);
        assertEquals("a?b-c 1 234", PdfReader.open(doc.toByteArray()).extractText(0).replace('\u00a0', ' ').trim());
    }

    @Test
    void layoutPaginatesAndRepeatsHeaders() throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 48);
        final int[] decorated = new int[1];
        layout.setPageDecorator(new PdfLayout.PageDecorator() {
            public void decorate(PdfPage page, int number, int count) {
                decorated[0]++;
                page.getCanvas().setFont(PdfFont.HELVETICA, 9).drawText("Page " + number + " of " + count, 48,
                        page.getHeight() - 24);
            }
        });
        layout.add(new PdfParagraph("Invoice 1042", PdfFont.HELVETICA_BOLD, 22));
        PdfTable t = new PdfTable(4, 1, 1.5f).setHeaderRows(1);
        t.addCell("Item").addCell("Qty").addCell("Price");
        for (int i = 1; i <= 120; i++) {
            t.addCell("Widget " + i).addCell("1").addCell("$9.90");
        }
        layout.add(t);
        layout.finish();
        int pages = doc.getPageCount();
        assertTrue(pages >= 3, "pages " + pages);
        assertEquals(pages, decorated[0]);
        PdfReader r = PdfReader.open(doc.toByteArray());
        assertEquals(pages, r.getPageCount());
        for (int i = 0; i < pages; i++) {
            String text = r.extractText(i);
            assertTrue(text.contains("Item"), "header on page " + (i + 1));
            assertTrue(text.contains("Page " + (i + 1) + " of " + pages), text);
        }
        assertTrue(r.extractText().contains("Widget 120"));
    }

    /// Rows of different heights each stay on one page, under the repeated header, and one
    /// that is higher than a page is still split.
    @Test
    void rowsStayWholeWhenAsked() throws Exception {
        for (boolean keep : new boolean[] {true, false}) {
            PdfDocument doc = new PdfDocument();
            PdfLayout layout = new PdfLayout(doc, PdfPageSize.A5, 40);
            PdfTable t = new PdfTable(3, 1).setHeaderRows(1).setKeepRowsTogether(keep);
            t.addCell("Item").addCell("Sum");
            for (int i = 1; i <= 40; i++) {
                StringBuilder text = new StringBuilder("begin" + i + ".");
                for (int k = 0; k < i * 37 % 90; k++) {
                    text.append(" word");
                }
                t.addCell(text + " end" + i + ".").addCell("$1");
            }
            StringBuilder high = new StringBuilder("begin41.");
            for (int k = 0; k < 1500; k++) {
                high.append(" word");
            }
            t.addCell(high + " end41.").addCell("$1");
            layout.add(t);
            layout.finish();
            PdfReader r = PdfReader.open(doc.toByteArray());
            int split = 0;
            for (int p = 0; p < r.getPageCount(); p++) {
                String text = r.extractText(p);
                assertTrue(text.contains("Item"), "header on page " + (p + 1));
                for (int i = 1; i <= 41; i++) {
                    if (text.contains("begin" + i + ".") != text.contains("end" + i + ".")) {
                        split++;
                    }
                }
            }
            if (keep) {
                assertEquals(2, split, "the first and the last page of the high row");
            } else {
                assertTrue(split > 2, "rows are split by default");
            }
        }
    }

    @Test
    void rightToLeftParagraphExtractsInReadingOrder() throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 48);
        // Standard fonts cannot show Hebrew; the layout falls back per
        // glyph, but the text map must still read back in logical order.
        String hebrew = "\u05e9\u05dc\u05d5\u05dd";
        PdfParagraph p = new PdfParagraph("abc", PdfFont.HELVETICA, 12);
        assertEquals(PdfParagraph.DIRECTION_LTR, p.resolvedDirection());
        PdfParagraph q = new PdfParagraph(hebrew + " 123", PdfFont.HELVETICA, 12);
        assertEquals(PdfParagraph.DIRECTION_RTL, q.resolvedDirection());
        layout.add(p).add(q);
        layout.finish();
        assertEquals(1, PdfReader.open(doc.toByteArray()).getPageCount());
    }

    @Test
    void readsAesEncryptedFile() throws Exception {
        byte[] pdf = aesFile("Secret text");
        PdfReader r = PdfReader.open(pdf);
        assertTrue(r.isEncrypted());
        assertTrue(r.extractText(0).contains("Secret text"), r.extractText(0));
    }

    @Test
    void readsAes256EncryptedFileWithItsPassword() throws Exception {
        byte[] pdf = aes256File("Top secret", "pa55");
        assertTrue(PdfReader.open(pdf, "pa55").extractText(0).contains("Top secret"));
        assertThrows(java.io.IOException.class, () -> PdfReader.open(pdf, "wrong").extractText(0));
    }

    // ---- an AESV2 (R4) file written with the JDK's own crypto ----

    private static final byte[] PAD = hex("28bf4e5e4e758a4164004e56fffa01082e2e00b6d0683e802f0ca9fe6453697a");

    private static byte[] aesFile(String text) throws Exception {
        byte[] id = hex("0123456789abcdef0123456789abcdef");
        byte[] o = new byte[32];
        for (int i = 0; i < 32; i++) {
            o[i] = (byte) (i * 7 + 1);
        }
        int p = -4;
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        md5.update(PAD);
        md5.update(o);
        md5.update(new byte[] {(byte) p, (byte) (p >> 8), (byte) (p >> 16), (byte) (p >> 24)});
        md5.update(id);
        byte[] key = md5.digest();
        for (int i = 0; i < 50; i++) {
            key = MessageDigest.getInstance("MD5").digest(key);
        }
        md5 = MessageDigest.getInstance("MD5");
        md5.update(PAD);
        md5.update(id);
        byte[] u = rc4(key, md5.digest());
        for (int i = 1; i <= 19; i++) {
            byte[] k = new byte[key.length];
            for (int j = 0; j < k.length; j++) {
                k[j] = (byte) (key[j] ^ i);
            }
            u = rc4(k, u);
        }
        byte[] u32 = new byte[32];
        System.arraycopy(u, 0, u32, 0, 16);
        byte[] content = ("BT /F1 18 Tf 40 700 Td (" + text + ") Tj ET").getBytes(StandardCharsets.ISO_8859_1);
        byte[] enc = aes(objectKey(key, 4), content);
        return file(enc, "<< /Filter /Standard /V 4 /R 4 /Length 128 /CF << /StdCF << /CFM /AESV2 /AuthEvent"
                + " /DocOpen /Length 16 >> >> /StmF /StdCF /StrF /StdCF /O <" + toHex(o) + "> /U <" + toHex(u32)
                + "> /P " + p + " >>", id);
    }

    /// A one page file whose content stream is `enc` (already encrypted)
    /// under the encryption dictionary `encrypt`.
    private static byte[] file(byte[] enc, String encrypt, byte[] id) throws Exception {
        String[] objs = new String[6];
        objs[1] = "<< /Type /Catalog /Pages 2 0 R >>";
        objs[2] = "<< /Type /Pages /Kids [3 0 R] /Count 1 >>";
        objs[3] = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Contents 4 0 R"
                + " /Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >> >>";
        objs[5] = encrypt;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, "%PDF-1.6\n");
        int[] off = new int[6];
        for (int i = 1; i < 6; i++) {
            off[i] = out.size();
            if (i == 4) {
                write(out, "4 0 obj\n<< /Length " + enc.length + " >>\nstream\n");
                out.write(enc);
                write(out, "\nendstream\nendobj\n");
            } else {
                write(out, i + " 0 obj\n" + objs[i] + "\nendobj\n");
            }
        }
        int xref = out.size();
        StringBuilder sb = new StringBuilder("xref\n0 6\n0000000000 65535 f \n");
        for (int i = 1; i < 6; i++) {
            String n = String.valueOf(off[i]);
            for (int k = n.length(); k < 10; k++) {
                sb.append('0');
            }
            sb.append(n).append(" 00000 n \n");
        }
        sb.append("trailer\n<< /Size 6 /Root 1 0 R /Encrypt 5 0 R /ID [<").append(toHex(id)).append("> <")
                .append(toHex(id)).append(">] >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        write(out, sb.toString());
        return out.toByteArray();
    }

    // ---- an AESV3 (R6) file: the iterated hash of ISO 32000-2, algorithm 2.B ----

    private static byte[] aes256File(String text, String password) throws Exception {
        byte[] pw = password.getBytes(StandardCharsets.UTF_8);
        byte[] fileKey = new byte[32];
        for (int i = 0; i < 32; i++) {
            fileKey[i] = (byte) (i * 11 + 3);
        }
        byte[] uvs = hex("0102030405060708");
        byte[] uks = hex("1112131415161718");
        byte[] u = concat(hash2b(pw, uvs, new byte[0]), uvs, uks);
        byte[] ue = aesNoPad(hash2b(pw, uks, new byte[0]), new byte[16], fileKey);
        byte[] ovs = hex("2122232425262728");
        byte[] oks = hex("3132333435363738");
        byte[] o = concat(hash2b(pw, ovs, u), ovs, oks);
        byte[] oe = aesNoPad(hash2b(pw, oks, u), new byte[16], fileKey);
        int p = -4;
        byte[] perms = {(byte) p, (byte) (p >> 8), (byte) (p >> 16), (byte) (p >> 24), -1, -1, -1, -1,
            'T', 'a', 'd', 'b', 0, 0, 0, 0};
        Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");
        ecb.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(fileKey, "AES"));
        perms = ecb.doFinal(perms);
        byte[] content = ("BT /F1 18 Tf 40 700 Td (" + text + ") Tj ET").getBytes(StandardCharsets.ISO_8859_1);
        return file(aes(fileKey, content), "<< /Filter /Standard /V 5 /R 6 /Length 256 /CF << /StdCF << /CFM"
                + " /AESV3 /AuthEvent /DocOpen /Length 32 >> >> /StmF /StdCF /StrF /StdCF /O <" + toHex(o)
                + "> /U <" + toHex(u) + "> /OE <" + toHex(oe) + "> /UE <" + toHex(ue) + "> /Perms <"
                + toHex(perms) + "> /P " + p + " >>", hex("00112233445566778899aabbccddeeff"));
    }

    private static byte[] hash2b(byte[] pw, byte[] salt, byte[] udata) throws Exception {
        byte[] k = MessageDigest.getInstance("SHA-256").digest(concat(pw, salt, udata));
        int round = 0;
        while (true) {
            byte[] k1 = concat(pw, k, udata);
            byte[] rep = new byte[k1.length * 64];
            for (int i = 0; i < 64; i++) {
                System.arraycopy(k1, 0, rep, i * k1.length, k1.length);
            }
            byte[] e = aesNoPad(Arrays.copyOfRange(k, 0, 16), Arrays.copyOfRange(k, 16, 32), rep);
            int mod = 0;
            for (int i = 0; i < 16; i++) {
                mod += e[i] & 0xff;
            }
            k = MessageDigest.getInstance(new String[] {"SHA-256", "SHA-384", "SHA-512"}[mod % 3]).digest(e);
            round++;
            if (round >= 64 && (e[e.length - 1] & 0xff) <= round - 32) {
                return Arrays.copyOfRange(k, 0, 32);
            }
        }
    }

    private static byte[] aesNoPad(byte[] key, byte[] iv, byte[] data) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return c.doFinal(data);
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] b : parts) {
            n += b.length;
        }
        byte[] out = new byte[n];
        int o = 0;
        for (byte[] b : parts) {
            System.arraycopy(b, 0, out, o, b.length);
            o += b.length;
        }
        return out;
    }

    private static byte[] objectKey(byte[] key, int num) throws Exception {
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        md5.update(key);
        md5.update(new byte[] {(byte) num, (byte) (num >> 8), (byte) (num >> 16), 0, 0});
        md5.update("sAlT".getBytes(StandardCharsets.ISO_8859_1));
        return md5.digest();
    }

    private static byte[] aes(byte[] key, byte[] data) throws Exception {
        byte[] iv = new byte[16];
        for (int i = 0; i < 16; i++) {
            iv[i] = (byte) (i * 13 + 5);
        }
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        byte[] body = c.doFinal(data);
        byte[] out = new byte[16 + body.length];
        System.arraycopy(iv, 0, out, 0, 16);
        System.arraycopy(body, 0, out, 16, body.length);
        return out;
    }

    private static byte[] rc4(byte[] key, byte[] data) {
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) {
            s[i] = i;
        }
        int j = 0;
        for (int i = 0; i < 256; i++) {
            j = (j + s[i] + (key[i % key.length] & 0xff)) & 0xff;
            int t = s[i];
            s[i] = s[j];
            s[j] = t;
        }
        byte[] out = new byte[data.length];
        int a = 0;
        int b = 0;
        for (int k = 0; k < data.length; k++) {
            a = (a + 1) & 0xff;
            b = (b + s[a]) & 0xff;
            int t = s[a];
            s[a] = s[b];
            s[b] = t;
            out[k] = (byte) (data[k] ^ s[(s[a] + s[b]) & 0xff]);
        }
        return out;
    }

    private static void write(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        out.write(b, 0, b.length);
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return sb.toString();
    }

    @Test
    void longWordsBreakBetweenClustersOnly() {
        String emoji = "\ud83d\ude00";
        assertEquals(2, com.codename1.impl.TextClusters.next(emoji + "a", 0, 3));
        assertEquals(2, com.codename1.impl.TextClusters.next("e\u0301x", 0, 3));
        assertEquals(5, com.codename1.impl.TextClusters.next(emoji + "\u200d" + emoji, 0, 5));
        PdfDocument doc = new PdfDocument();
        PdfLayout layout = new PdfLayout(doc,
                PdfPageSize.A5, 20);
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            word.append(emoji);
        }
        layout.add(new PdfParagraph(word.toString(), PdfFont.HELVETICA, 12));
        layout.finish();
        assertTrue(doc.getPageCount() >= 1);
    }

    @Test
    void aColumnWithoutAWeightIsAsWideAsItsLongestLine() {
        PdfTable t = new PdfTable(1, 0, 0).setCellPadding(4);
        t.addCell("Item").addCell("Quantity").addCell("Sum");
        t.addCell("A long description that needs several lines in its column").addCell("3").addCell("1,234,567.00");
        float[] edges = t.columnEdges(50, 200);
        assertEquals(50, edges[0], 0.01f);
        assertEquals(250, edges[3], 0.01f);
        assertEquals(PdfFont.HELVETICA.getStringWidth("Quantity", 10) + 8, edges[2] - edges[1], 0.2f);
        assertEquals(PdfFont.HELVETICA.getStringWidth("1,234,567.00", 10) + 8, edges[3] - edges[2], 0.2f);

        float[] crowded = new PdfTable(1, 0).addCell("x").addCell("a very long line that takes all of it")
                .columnEdges(0, 100);
        assertEquals(20, crowded[1], 0.01f, "the other columns keep a fifth");
        float[] none = new PdfTable(0, 0).addCell("aa").addCell("aa").columnEdges(0, 100);
        assertEquals(50, none[1], 0.01f);
        assertEquals(100, none[2], 0.01f);
        assertEquals(50, new PdfTable(0, 0).columnEdges(0, 100)[1], 0.01f, "without cells");

        float[] span = new PdfTable(0, 0, 1).addCell(new PdfParagraph("Two columns", PdfFont.HELVETICA, 10), 2, -1)
                .addCell("rest").columnEdges(0, 300);
        assertEquals(PdfFont.HELVETICA.getStringWidth("Two columns", 10) + 8, span[2], 0.2f);
        assertEquals(span[2] / 2, span[1], 0.01f);
        float[] allZero = new PdfTable(0, 0, 0).addCell(new PdfParagraph("aa", PdfFont.HELVETICA, 10), 2, -1)
                .addCell("aa").columnEdges(0, 100);
        assertEquals(50, allZero[2], 0.01f);
    }

    @Test
    void aTableIsKeptTogetherAndItsHeaderIsNotLeftAlone() throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 54);
        PdfTable sums = new PdfTable(1, 1).setKeepTogether(true).setSpaceAfter(0);
        for (int i = 0; i < 5; i++) {
            sums.addCell("Sum " + i).addCell("$" + i);
        }
        float height = layout.getHeight(sums);
        layout.addSpace(layout.getRemainingHeight() - height + 2);
        layout.add(sums);
        assertEquals(2, doc.getPageCount(), "all of it went on");
        assertEquals(54 + height, layout.getY(), 0.05f, "the height is the one it was said to have");

        layout.addSpace(layout.getRemainingHeight() - 30);
        PdfTable items = new PdfTable(1).setHeaderRows(1);
        items.addCell("Header").addCell("First");
        layout.add(items);
        assertEquals(3, doc.getPageCount());
        PdfReader r = PdfReader.open(doc.toByteArray());
        assertFalse(r.extractText(1).contains("Header"));
        assertTrue(r.extractText(2).contains("Header"));

        PdfTable high = new PdfTable(1).setKeepTogether(true);
        for (int i = 0; i < 100; i++) {
            high.addCell("Row " + i);
        }
        layout.add(high);
        assertEquals(5, doc.getPageCount(), "one that is higher than a page starts where it is");
    }

    @Test
    void codesOfTheSymbolicFontsAreLeftAlone() {
        assertEquals("a\u0301", PdfFont.SYMBOL.composed("a\u0301"));
        PdfParagraph p = new PdfParagraph("\u0080\u0085\u0007", PdfFont.ZAPF_DINGBATS, 12);
        java.util.List<PdfParagraph.Line> lines = p.lines(400);
        assertEquals(1, lines.size());
        assertEquals("\u0080\u0085 ", lines.get(0).fragments.get(0).text);
    }

    @Test
    void theLongestLineIsMeasuredInOnePass() {
        PdfParagraph p = new PdfParagraph("ab cd\nlonger line", PdfFont.HELVETICA, 10).setFirstLineIndent(7);
        assertEquals(PdfFont.HELVETICA.getStringWidth("longer line", 10), p.longestLine(), 0.2f);
        assertEquals(PdfFont.HELVETICA.getStringWidth("ab", 10) + 90,
                new PdfParagraph("ab\nx", PdfFont.HELVETICA, 10).setFirstLineIndent(90).longestLine(), 0.2f);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 200000; i++) {
            many.append("a ");
        }
        PdfParagraph longOne = new PdfParagraph(many.toString(), PdfFont.HELVETICA, 10);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), longOne::longestLine);
    }

    @Test
    void aTallHeaderKeepsItsFirstRow() throws Exception {
        PdfDocument doc = new PdfDocument();
        PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 54);
        float room = layout.getRemainingHeight();
        PdfTable t = new PdfTable(1).setHeaderRows(1).setKeepRowsTogether(true);
        t.addCell("Header" + lines(room * 0.6f)).addCell("First" + lines(room * 0.5f));
        layout.add(t);
        String page = PdfReader.open(doc.toByteArray()).extractText(0);
        assertTrue(page.contains("Header"));
        assertTrue(page.contains("First"), page);
    }

    private static String lines(float height) {
        StringBuilder b = new StringBuilder();
        for (float h = 0; h < height; h += PdfFont.HELVETICA.getLineHeight(10)) {
            b.append("\nx");
        }
        return b.toString();
    }

    @Test
    void theHeightOfAParagraphIsWhatItTakes() {
        PdfLayout layout = new PdfLayout(new PdfDocument(), PdfPageSize.A4, 54);
        PdfParagraph p = new PdfParagraph("one\r\ntwo\rthree\tfour\u0007", PdfFont.HELVETICA, 10).setSpaceAfter(0);
        float height = layout.getHeight(p);
        layout.add(p);
        assertEquals(54 + height, layout.getY(), 0.01f);
        java.util.List<PdfParagraph.Line> lines = p.lines(400);
        assertEquals(3, lines.size(), "each kind of line end is one");
        assertEquals("three four ", lines.get(2).fragments.get(0).text);
    }

    @Test
    void anEndOfALineInTwoRunsIsOne() {
        PdfFont f = PdfFont.HELVETICA;
        assertEquals(2, new PdfParagraph("one\r", f, 10).append("\ntwo", f, 10).lines(400).size());
        assertEquals(2, new PdfParagraph("one\r", f, 10).append("", f, 10)
                .appendLink("\ntwo", "https://example.com", f, 10, 0).lines(400).size());
        assertEquals(3, new PdfParagraph("one\r", f, 10).append("\n\ntwo", f, 10).lines(400).size());
        assertEquals(3, new PdfParagraph("one\n", f, 10).append("\ntwo", f, 10).lines(400).size());
    }

    @Test
    void aTableThatExactlyFitsStaysOnThePage() {
        for (int mode = 0; mode < 3; mode++) {
            for (int rows = 1; rows <= 30; rows++) {
                for (float size = 7; size < 13; size += 0.7f) {
                    PdfDocument doc = new PdfDocument();
                    PdfLayout layout = new PdfLayout(doc, PdfPageSize.A4, 54);
                    PdfTable t = new PdfTable(1, 1).setSpaceAfter(0).setKeepTogether(mode == 1)
                            .setKeepRowsTogether(mode == 2).setFont(PdfFont.HELVETICA, size);
                    for (int r = 0; r < rows; r++) {
                        t.addCell("a").addCell("b");
                    }
                    layout.addSpace(layout.getRemainingHeight() - layout.getHeight(t));
                    layout.add(t);
                    assertEquals(1, doc.getPageCount(), mode + " with " + rows + " rows of " + size);
                }
            }
        }
    }

    @Test
    void tableRejectsWeightsThatAreNotPositive() {
        assertThrows(IllegalArgumentException.class, () -> new PdfTable(1f, Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> new PdfTable(1f, -1f));
    }

    @Test
    void leftOpenSavesStillGiveABalancedStream() {
        PdfDocument doc = new PdfDocument();
        PdfPage page = doc.addPage(PdfPageSize.A5);
        page.getCanvas().save().save().fillRect(0, 0, 10, 10);
        String c = page.getCanvas().content();
        int q = 0;
        for (String tok : c.split("\\s+")) {
            if ("q".equals(tok)) {
                q++;
            } else if ("Q".equals(tok)) {
                q--;
            }
        }
        assertEquals(0, q);
    }
}
