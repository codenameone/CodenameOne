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
package com.codename1.wordprocessing;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Round trips a corpus of real word-processing files -- LibreOffice's Writer test documents --
/// through the reader, the layout and both writers, and records what each step lost.
///
/// Skipped unless `-Doffice.loCorpus=<dir>` names a directory; the corpus is never part of the
/// tree. Every `.docx`, `.odt`, `.doc` and `.rtf` under it is opened, laid out with a fixed
/// measurer, saved to DOCX and ODT, and each save is reopened. One tab-separated line per file
/// and target goes to `-Doffice.loCorpusReport` (default `report.tsv` inside the corpus): the
/// outcome, the exception if any, the structure counts before and after, and the timings. The
/// test never fails on a finding; it is a measuring tool, and the report is what it produces.
class LibreOfficeCorpusTest {

    private static final long TIMEOUT_MS = 30000L;

    private static final String[] COUNT_NAMES = {"chars", "paras", "tables", "cells", "lists",
        "headings", "notes", "sections", "fields", "bookmarks", "comments", "revisions", "pictures",
        "equations"};

    @Test
    void roundTripCorpus() throws Exception {
        String dir = System.getProperty("office.loCorpus");
        assumeTrue(dir != null && dir.length() > 0, "set -Doffice.loCorpus=<dir> to run");
        File root = new File(dir);
        List<File> files = new ArrayList<File>();
        collect(root, files);
        Collections.sort(files);
        String reportPath = System.getProperty("office.loCorpusReport",
                new File(root, "report.tsv").getPath());
        ExecutorService pool = Executors.newCachedThreadPool(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "lo-corpus");
                t.setDaemon(true);
                return t;
            }
        });
        Writer out = new OutputStreamWriter(new FileOutputStream(reportPath), StandardCharsets.UTF_8);
        try {
            StringBuilder head = new StringBuilder("file\tstage\toutcome\tdetail\treadMs\tlayoutMs\tpages");
            for (String n : COUNT_NAMES) {
                head.append('\t').append(n);
            }
            out.write(head.append('\n').toString());
            for (final File f : files) {
                final String rel = f.getPath().substring(root.getPath().length() + 1);
                Future<String> job = pool.submit(new Callable<String>() {
                    @Override
                    public String call() {
                        return process(f, rel);
                    }
                });
                String lines;
                try {
                    lines = job.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
                } catch (TimeoutException ex) {
                    job.cancel(true);
                    lines = rel + "\tread\tTIMEOUT\t\n";
                }
                out.write(lines);
                out.flush();
            }
        } finally {
            out.close();
            pool.shutdownNow();
        }
    }

    private static void collect(File dir, List<File> out) {
        File[] list = dir.listFiles();
        if (list == null) {
            return;
        }
        for (File f : list) {
            if (f.isDirectory()) {
                collect(f, out);
            } else if (formatOf(f.getName()) != null) {
                out.add(f);
            }
        }
    }

    static Document.Format formatOf(String name) {
        if (endsWith(name, ".docx")) {
            return Document.Format.DOCX;
        }
        if (endsWith(name, ".odt")) {
            return Document.Format.ODT;
        }
        if (endsWith(name, ".doc")) {
            return Document.Format.DOC;
        }
        if (endsWith(name, ".rtf")) {
            return Document.Format.RTF;
        }
        return null;
    }

    private static boolean endsWith(String name, String ext) {
        return name.length() > ext.length()
                && name.regionMatches(true, name.length() - ext.length(), ext, 0, ext.length());
    }

    private static String process(File f, String rel) {
        StringBuilder out = new StringBuilder();
        Document doc;
        long t0 = System.currentTimeMillis();
        try {
            byte[] data = readAll(f);
            doc = Document.read(new ByteArrayInputStream(data), formatOf(f.getName()));
        } catch (Throwable ex) {
            line(out, rel, "read", outcome(ex), describe(ex), System.currentTimeMillis() - t0, -1, -1, null);
            return out.toString();
        }
        long readMs = System.currentTimeMillis() - t0;
        int[] before = counts(doc);
        long t1 = System.currentTimeMillis();
        int pages = -1;
        String layoutError = null;
        try {
            pages = new DocumentLayout(doc, DocumentLayoutTest.FIXED).getPageCount();
        } catch (Throwable ex) {
            layoutError = describe(ex);
        }
        long layoutMs = System.currentTimeMillis() - t1;
        line(out, rel, "read", layoutError == null ? "OK" : "LAYOUT_FAIL",
                layoutError == null ? "" : layoutError, readMs, layoutMs, pages, before);
        roundTrip(out, rel, "docx", doc, Document.Format.DOCX, before);
        roundTrip(out, rel, "odt", doc, Document.Format.ODT, before);
        return out.toString();
    }

    private static void roundTrip(StringBuilder out, String rel, String stage, Document doc,
            Document.Format format, int[] before) {
        long t0 = System.currentTimeMillis();
        byte[] saved;
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            doc.write(bo, format);
            saved = bo.toByteArray();
        } catch (Throwable ex) {
            line(out, rel, stage, "WRITE_FAIL", describe(ex), System.currentTimeMillis() - t0, -1, -1, null);
            return;
        }
        Document back;
        try {
            back = Document.read(new ByteArrayInputStream(saved), format);
        } catch (Throwable ex) {
            line(out, rel, stage, "REOPEN_FAIL", describe(ex), System.currentTimeMillis() - t0, -1, -1, null);
            return;
        }
        long ms = System.currentTimeMillis() - t0;
        int[] after = counts(back);
        StringBuilder lost = new StringBuilder();
        for (int i = 0; i < before.length; i++) {
            boolean loss = i == 0 ? after[0] < before[0] * 98L / 100 : after[i] < before[i];
            if (loss) {
                if (lost.length() > 0) {
                    lost.append(',');
                }
                lost.append(COUNT_NAMES[i]).append(':').append(before[i]).append("->").append(after[i]);
            }
        }
        line(out, rel, stage, lost.length() == 0 ? "OK" : "LOSS", lost.toString(), ms, -1, -1, after);
    }

    private static String outcome(Throwable ex) {
        return ex instanceof IOException ? "READ_REJECT" : "READ_CRASH";
    }

    private static String describe(Throwable ex) {
        StringBuilder b = new StringBuilder(ex.getClass().getSimpleName());
        String m = ex.getMessage();
        if (m != null) {
            b.append(": ").append(m.length() > 120 ? m.substring(0, 120) : m);
        }
        StackTraceElement[] st = ex.getStackTrace();
        if (st.length > 0) {
            b.append(" @").append(st[0].getClassName().substring(st[0].getClassName().lastIndexOf('.') + 1))
                    .append(':').append(st[0].getLineNumber());
        }
        String s = b.toString();
        StringBuilder clean = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            clean.append(c == '\t' || c == '\n' || c == '\r' ? ' ' : c);
        }
        return clean.toString();
    }

    private static void line(StringBuilder out, String rel, String stage, String outcome, String detail,
            long ms, long layoutMs, int pages, int[] counts) {
        out.append(rel).append('\t').append(stage).append('\t').append(outcome).append('\t').append(detail)
                .append('\t').append(ms).append('\t').append(layoutMs).append('\t').append(pages);
        if (counts != null) {
            for (int c : counts) {
                out.append('\t').append(c);
            }
        }
        out.append('\n');
    }

    private static byte[] readAll(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n = in.read(buf);
            while (n > 0) {
                bo.write(buf, 0, n);
                n = in.read(buf);
            }
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    /// Structure counts in [#COUNT_NAMES] order.
    static int[] counts(Document doc) {
        int[] c = new int[COUNT_NAMES.length];
        String text = doc.plainText();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > ' ') {
                c[0]++;
            }
        }
        countBlocks(doc.blocks, c, 0);
        c[10] = doc.comments.size();
        return c;
    }

    private static void countBlocks(List<Block> blocks, int[] c, int depth) {
        if (blocks == null || depth > 64) {
            return;
        }
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                c[1]++;
                if (p.list != null && p.list.length() > 0) {
                    c[4]++;
                }
                if (p.isHeading()) {
                    c[5]++;
                }
                if (p.bookmarks != null) {
                    c[9] += p.bookmarks.size();
                }
                countRuns(p.text, c, depth);
            } else if (b instanceof Table) {
                Table t = (Table) b;
                c[2]++;
                for (int r = 0; r < t.rows(); r++) {
                    for (int col = 0; col < t.columns(); col++) {
                        c[3]++;
                        countBlocks(t.cell(r, col), c, depth + 1);
                    }
                }
            } else if (b instanceof SectionBreak) {
                c[7]++;
            } else if (b instanceof Picture) {
                c[12]++;
                countShape(((Picture) b).shape, c, depth);
            }
        }
    }

    private static void countRuns(RichText text, int[] c, int depth) {
        if (text == null) {
            return;
        }
        for (int i = 0; i < text.runCount(); i++) {
            TextStyle s = text.runStyle(i);
            if (s != null && s.revision != null) {
                c[11]++;
            }
            Inline o = text.runObject(i);
            if (o instanceof Note) {
                c[6]++;
                countBlocks(((Note) o).blocks, c, depth + 1);
            } else if (o instanceof Field) {
                c[8]++;
            } else if (o instanceof Picture) {
                c[12]++;
                countShape(((Picture) o).shape, c, depth);
            } else if (o instanceof Equation) {
                c[13]++;
            }
        }
    }

    // a text box's characters and blocks count like the body's: Word counts them too
    private static void countShape(DrawingShape s, int[] c, int depth) {
        if (s == null) {
            return;
        }
        for (int i = 0; i < s.text.length(); i++) {
            if (s.text.charAt(i) > ' ') {
                c[0]++;
            }
        }
        countBlocks(s.content(), c, depth + 1);
    }
}
