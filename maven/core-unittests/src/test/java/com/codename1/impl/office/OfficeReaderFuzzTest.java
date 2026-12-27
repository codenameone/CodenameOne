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

import com.codename1.junit.UITestBase;
import com.codename1.presentation.Presentation;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every office reader is handed damaged copies of real files: truncated, with bytes flipped,
/// with length fields overwritten, and -- inside a zip package -- with one part damaged and the
/// package rebuilt, so the damage reaches the XML and record parsers instead of stopping at the
/// zip's checksum. A file from a stranger is untrusted input; whatever it holds, a read either
/// succeeds or throws IOException, and does so in bounded time. Anything else -- a runtime
/// exception, an OutOfMemoryError, a stack overflow, a read that never returns -- is a document
/// that crashes or hangs the application that opens it. A zip package that reads is also saved
/// back over itself, through `PackagePassthrough`, which reads the source's markup a second time.
///
/// The mutations are seeded, so a failure names the fixture and the mutation that reproduce it.
class OfficeReaderFuzzTest extends UITestBase {
    private static final long SEED = 20261227L;
    private static final int RAW_MUTANTS = 120;
    private static final int PART_MUTANTS = 150;
    private static final long TIME_LIMIT_MS = 15000;

    private interface Reader {
        void read(byte[] data) throws IOException;
    }

    private static final class Fixture {
        final String name;
        final byte[] data;
        final Reader reader;

        Fixture(String name, byte[] data, Reader reader) {
            this.name = name;
            this.data = data;
            this.reader = reader;
        }
    }

    private static byte[] resource(String path) throws IOException {
        InputStream in = OfficeReaderFuzzTest.class.getResourceAsStream(path);
        if (in == null) {
            throw new IOException("missing fixture " + path);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static boolean isZip(byte[] data) {
        return data.length > 4 && data[0] == 'P' && data[1] == 'K';
    }

    // What saving over the opened file does after the writer: the parts the model does not
    // hold are carried from the source, which is the damaged file itself.
    private static void saveOver(byte[] source, byte[] written) throws IOException {
        PackagePassthrough.carry(source, written);
        PackagePassthrough.losses(source, written);
    }

    private static Reader doc(final Document.Format f) {
        return new Reader() {
            public void read(byte[] data) throws IOException {
                Document m = Document.read(new ByteArrayInputStream(data), f);
                if (isZip(data) && f != Document.Format.PAGES) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    m.write(b, f);
                    saveOver(data, b.toByteArray());
                }
            }
        };
    }

    private static Reader book(final Workbook.Format f) {
        return new Reader() {
            public void read(byte[] data) throws IOException {
                Workbook m = Workbook.read(new ByteArrayInputStream(data), f);
                if (isZip(data)) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    m.write(b, f);
                    saveOver(data, b.toByteArray());
                }
            }
        };
    }

    private static Reader deck(final Presentation.Format f) {
        return new Reader() {
            public void read(byte[] data) throws IOException {
                Presentation m = Presentation.read(new ByteArrayInputStream(data), f);
                if (isZip(data) && f != Presentation.Format.KEY) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    m.write(b, f);
                    saveOver(data, b.toByteArray());
                }
            }
        };
    }

    private List<Fixture> fixtures() throws IOException {
        List<Fixture> out = new ArrayList<Fixture>();
        out.add(new Fixture("textutil.docx", resource("/wordprocessing/textutil.docx"), doc(Document.Format.DOCX)));
        out.add(new Fixture("pages.docx", resource("/wordprocessing/pages.docx"), doc(Document.Format.DOCX)));
        out.add(new Fixture("textutil.odt", resource("/wordprocessing/textutil.odt"), doc(Document.Format.ODT)));
        out.add(new Fixture("page-break.doc", resource("/com/codename1/impl/office/poi/page-break.doc"),
                doc(Document.Format.DOC)));
        out.add(new Fixture("calc.xlsx", resource("/spreadsheet-fixtures/calc.xlsx"), book(Workbook.Format.XLSX)));
        out.add(new Fixture("calc.ods", resource("/spreadsheet-fixtures/calc.ods"), book(Workbook.Format.ODS)));
        out.add(new Fixture("basic.xls", resource("/xls/basic.xls"), book(Workbook.Format.XLS)));
        out.add(new Fixture("MissingBits.xls", resource("/com/codename1/impl/office/poi/MissingBits.xls"),
                book(Workbook.Format.XLS)));
        byte[] ppt = resource("/com/codename1/impl/office/poi/Single_Coloured_Page.ppt");
        out.add(new Fixture("Single_Coloured_Page.ppt", ppt, deck(Presentation.Format.PPT)));
        // encrypted files: the damage must not get past the password check as a crash
        out.add(new Fixture("agile.docx", resource("/office-crypto/libreoffice/agile.docx"), doc(Document.Format.DOCX)));
        out.add(new Fixture("wholesome.odt", resource("/office-crypto/wholesome.odt"), doc(Document.Format.ODT)));
        out.add(new Fixture("blowfish.odt", resource("/office-crypto/blowfish.odt"), doc(Document.Format.ODT)));
        out.add(new Fixture("rc4-cryptoapi.xls", resource("/office-crypto/rc4-cryptoapi.xls"), book(Workbook.Format.XLS)));
        out.add(new Fixture("rc4.doc", resource("/office-crypto/rc4.doc"), doc(Document.Format.DOC)));

        // Keynote and Pages: no real file is in the tree, so the synthetic packages the reader
        // tests build. The zip-part mutations reach the protobuf through their literal-only Snappy.
        out.add(new Fixture("synthetic.key", com.codename1.presentation.IwaFixtures.keynote(),
                deck(Presentation.Format.KEY)));
        out.add(new Fixture("synthetic.pages", com.codename1.presentation.IwaFixtures.pages(),
                doc(Document.Format.PAGES)));

        // no fixture exists for these, so the library writes one from a document it read
        Document text = Document.read(new ByteArrayInputStream(resource("/wordprocessing/textutil.docx")),
                Document.Format.DOCX);
        out.add(new Fixture("written.rtf", write(text, Document.Format.RTF), doc(Document.Format.RTF)));
        Presentation slides = Presentation.read(new ByteArrayInputStream(ppt), Presentation.Format.PPT);
        Presentation.Format[] decks = {Presentation.Format.PPTX, Presentation.Format.ODP};
        for (Presentation.Format f : decks) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            slides.write(b, f);
            out.add(new Fixture("written." + f, b.toByteArray(), deck(f)));
        }
        return out;
    }

    private static byte[] write(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        d.write(b, f);
        return b.toByteArray();
    }

    /// Damages the file's bytes directly.
    private static byte[] rawMutant(byte[] src, Random r, StringBuilder how) {
        byte[] b = src.clone();
        switch (r.nextInt(4)) {
            case 0: {
                int len = r.nextInt(Math.max(1, b.length));
                how.append("truncate to ").append(len);
                byte[] t = new byte[len];
                System.arraycopy(b, 0, t, 0, len);
                return t;
            }
            case 1: {
                int n = 1 + r.nextInt(8);
                how.append("flip ").append(n).append(" bytes");
                for (int i = 0; i < n; i++) {
                    b[r.nextInt(b.length)] ^= (byte) (1 + r.nextInt(255));
                }
                return b;
            }
            default: {
                // a length or count field read as huge or negative
                int at = r.nextInt(Math.max(1, b.length - 4));
                byte fill = r.nextBoolean() ? (byte) 0xff : (byte) 0x7f;
                how.append("overwrite 4 bytes at ").append(at).append(" with ").append(fill & 0xff);
                for (int i = 0; i < 4 && at + i < b.length; i++) {
                    b[at + i] = fill;
                }
                return b;
            }
        }
    }

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> parts = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data));
        ZipEntry e;
        byte[] buf = new byte[8192];
        while ((e = z.getNextEntry()) != null) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            int n;
            while ((n = z.read(buf)) > 0) {
                o.write(buf, 0, n);
            }
            parts.put(e.getName(), o.toByteArray());
        }
        return parts;
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            ZipEntry ze = new ZipEntry(e.getKey());
            if ("mimetype".equals(e.getKey())) {
                ze.setMethod(ZipEntry.STORED);
                ze.setSize(e.getValue().length);
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                crc.update(e.getValue());
                ze.setCrc(crc.getValue());
            }
            z.putNextEntry(ze);
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }

    private static final String[] NUMBERS = {"-1", "0", "2147483648", "99999999999999999999", "1e308", "NaN",
        "-2147483648", "65536"};

    /// Damages one part of a zip package and rebuilds the package.
    private static byte[] partMutant(Map<String, byte[]> parts, Random r, StringBuilder how) throws IOException {
        List<String> names = new ArrayList<String>(parts.keySet());
        List<String> xml = new ArrayList<String>();
        for (String n : names) {
            if (n.endsWith(".xml") || n.endsWith(".rels") || n.endsWith(".iwa")) {
                xml.add(n);
            }
        }
        String target = !xml.isEmpty() && r.nextInt(4) != 0 ? xml.get(r.nextInt(xml.size()))
                : names.get(r.nextInt(names.size()));
        byte[] b = parts.get(target);
        byte[] m;
        String text = new String(b, "ISO-8859-1");
        switch (r.nextInt(5)) {
            case 0: {
                int len = r.nextInt(Math.max(1, b.length));
                how.append(target).append(": truncate to ").append(len);
                m = new byte[len];
                System.arraycopy(b, 0, m, 0, len);
                break;
            }
            case 1: {
                m = b.clone();
                int n = 1 + r.nextInt(6);
                how.append(target).append(": flip ").append(n).append(" bytes");
                for (int i = 0; i < n && m.length > 0; i++) {
                    m[r.nextInt(m.length)] ^= (byte) (1 + r.nextInt(255));
                }
                break;
            }
            case 2: {
                // every quoted number becomes an extreme one
                String num = NUMBERS[r.nextInt(NUMBERS.length)];
                how.append(target).append(": every quoted number becomes ").append(num);
                m = text.replaceAll("\"-?[0-9]+(\\.[0-9]+)?\"", "\"" + num + "\"").getBytes("ISO-8859-1");
                break;
            }
            case 3: {
                // deep element nesting just after the root element starts
                int at = text.indexOf('>', text.indexOf("<", text.startsWith("<?") ? text.indexOf("?>") + 2 : 0));
                at = at < 0 ? 0 : at + 1;
                StringBuilder deep = new StringBuilder();
                for (int i = 0; i < 50000; i++) {
                    deep.append("<a>");
                }
                how.append(target).append(": 50000 nested elements at ").append(at);
                m = (text.substring(0, at) + deep + text.substring(at)).getBytes("ISO-8859-1");
                break;
            }
            default: {
                // a part goes missing
                how.append(target).append(": removed");
                Map<String, byte[]> copy = new LinkedHashMap<String, byte[]>(parts);
                copy.remove(target);
                return zip(copy);
            }
        }
        Map<String, byte[]> copy = new LinkedHashMap<String, byte[]>(parts);
        copy.put(target, m);
        return zip(copy);
    }

    /// Reads on a thread of its own, so a read that never returns fails this test instead of
    /// hanging the build. Answers null when the read was acceptable.
    private static String attempt(final Reader reader, final byte[] data) {
        final AtomicReference<Throwable> thrown = new AtomicReference<Throwable>();
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    reader.read(data);
                } catch (IOException expected) {
                    // a damaged file may be refused, but not by a parser that failed and was
                    // caught on the way out: that is a crash the next caller may not catch
                    for (Throwable c = expected.getCause(); c != null; c = c.getCause()) {
                        if ((c instanceof RuntimeException || c instanceof Error) && !fromJdkZip(c)) {
                            thrown.set(c);
                            return;
                        }
                    }
                } catch (Throwable e) {
                    thrown.set(e);
                }
            }
        }, "office-fuzz");
        t.setDaemon(true);
        t.start();
        try {
            t.join(TIME_LIMIT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (t.isAlive()) {
            // the daemon thread is abandoned; it cannot keep the JVM alive
            StackTraceElement[] st = t.getStackTrace();
            return "no answer after " + TIME_LIMIT_MS + " ms at " + frame(st);
        }
        Throwable e = thrown.get();
        if (e == null) {
            return null;
        }
        return e.getClass().getName() + " at " + frame(e.getStackTrace());
    }

    /// The JDK's ZipInputStream throws IllegalArgumentException for an entry name that is not
    /// valid UTF-8; the readers catch it on purpose, and it is not a parser of ours failing.
    private static boolean fromJdkZip(Throwable c) {
        StackTraceElement[] st = c.getStackTrace();
        return c instanceof IllegalArgumentException && st.length > 0
                && st[0].getClassName().startsWith("java.util.zip.");
    }

    private static String frame(StackTraceElement[] st) {
        for (StackTraceElement f : st) {
            if (f.getClassName().startsWith("com.codename1.")) {
                return f.getClassName() + "." + f.getMethodName() + ":" + f.getLineNumber();
            }
        }
        return st.length > 0 ? st[0].toString() : "?";
    }

    @Test
    void aDamagedFileIsReadOrRefusedNeverACrashOrAHang() throws IOException {
        Random r = new Random(SEED);
        // one example per distinct failure (kind and place), with how to reproduce it
        Map<String, String> failures = new LinkedHashMap<String, String>();
        for (Fixture f : fixtures()) {
            assertTrue(attempt(f.reader, f.data) == null, f.name + " must read undamaged: "
                    + attempt(f.reader, f.data));
            boolean isZip = isZip(f.data);
            Map<String, byte[]> parts = isZip ? unzip(f.data) : null;
            for (int i = 0; i < RAW_MUTANTS + (isZip ? PART_MUTANTS : 0); i++) {
                StringBuilder how = new StringBuilder();
                byte[] m = i < RAW_MUTANTS ? rawMutant(f.data, r, how) : partMutant(parts, r, how);
                String fail = attempt(f.reader, m);
                if (fail != null && !failures.containsKey(fail)) {
                    failures.put(fail, f.name + " #" + i + " (" + how + ")");
                }
            }
        }
        StringBuilder report = new StringBuilder();
        for (Map.Entry<String, String> e : failures.entrySet()) {
            report.append("\n  ").append(e.getKey()).append("\n      from ").append(e.getValue());
        }
        assertTrue(failures.isEmpty(), failures.size() + " distinct failures:" + report);
    }
}
