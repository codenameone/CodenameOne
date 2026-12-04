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
package com.codenameone.office.edit;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.wordprocessing.Document;
import com.codenameone.office.model.PartKind;
import java.util.List;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.wordprocessing.Source;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.storage.LocalStorageProvider;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A LaTeX file opens with the BibTeX database beside it, citations are checked against
/// that database in the source pane, and the database is written back only when it changed.
@CodenameOneTest
public class TexBibliographyTest {
    static final String TEX = "\\documentclass{article}\n\\begin{document}\nSee \\cite{knuth84}.\n\n"
            + "\\bibliography{refs}\n\\end{document}\n";
    static final String BIB = "@book{knuth84, author={Donald Knuth}, title={TAOCP}, year=1968}\n";

    @Test
    public void bibPathFollowsTheBibliographyCommandElseTheFileName() {
        assertEquals("/d/refs.bib", Imports.bibPath("/d/paper.tex", TEX));
        assertEquals("/d/paper.bib", Imports.bibPath("/d/paper.tex", "no bibliography here"));
        assertEquals("/d/paper.bib", Imports.bibPath("/d/paper.tex", "% \\bibliography{old}\n"));
        assertEquals("/d/a.bib", Imports.bibPath("/d/paper.tex", "\\bibliography{a.bib,b}"));
    }

    @Test
    public void openedWithTheDatabaseResolvesCitationsAndKeepsItUntouched() throws Exception {
        PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT,
                TEX.getBytes("UTF-8"), "tex", BIB);
        Document d = ed.getModel().getDocument();
        assertEquals(1, d.sources.size());
        assertTrue(d.toString(Document.Format.TEXT).indexOf("TAOCP") >= 0);
        assertNull(ed.changedBib());
    }

    @Test
    public void latexDiagnosticsCheckCitationsAgainstTheSources() {
        Document d = Document.fromTex(TEX, BIB, null);
        List<CodeDiagnostic> ok = MarkupPane.diagnostics(TEX, Document.Format.TEX, d);
        assertTrue(ok.isEmpty(), String.valueOf(ok.size()));
        List<CodeDiagnostic> bad = MarkupPane.diagnostics(TEX + "\\cite{nope} \\ref{x} {", Document.Format.TEX, d);
        assertEquals(3, bad.size());
    }

    static final String BIB2 = "% refs\n@book{knuth84, author={Donald Knuth}, title={TAOCP}, year=1968}\n\n"
            + "@book{lamport94, author={Leslie Lamport}, title={LaTeX}, year=1994}\n";

    private static String dir() {
        String d = FileSystemStorage.getInstance().getAppHomePath() + "texbib-" + System.nanoTime() + "/";
        FileSystemStorage.getInstance().mkdir(d);
        return d;
    }

    private static byte[] load(String path) throws Exception {
        try (InputStream in = FileSystemStorage.getInstance().openInputStream(path)) {
            return Util.readInputStream(in);
        }
    }

    private static void store(String path, String text) throws Exception {
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(text.getBytes("UTF-8"));
        }
    }

    // opens d/paper.tex beside d/refs.bib the way the app opens a device file
    private static PartEditors.DocEditor openPaper(String d) throws Exception {
        store(d + "paper.tex", TEX);
        store(d + "refs.bib", BIB2);
        OfficeFile f = Imports.read(d + "paper.tex", load(d + "paper.tex"));
        assertEquals(BIB2, f.getBib());
        return (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData(),
                f.getMarkup(), f.getBib());
    }

    private static SaveTarget target(String d) {
        return new SaveTarget(new LocalStorageProvider(d + "store/"), d + "paper.tex", PartKind.DOCUMENT, "tex");
    }

    @Test
    public void editedSourceIsWrittenToTheSiblingDatabaseOnSave() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir();
            PartEditors.DocEditor ed = openPaper(d);
            Document doc = ed.getModel().getDocument();
            assertEquals(2, doc.sources.size());
            assertTrue(doc.toString(Document.Format.TEXT).indexOf("TAOCP") >= 0);
            List<Source> s = new ArrayList<Source>(doc.sources);
            Source k = s.get(0);
            s.set(0, new Source(k.tag, k.type, k.author, "The Art", k.year, k.publisher, k.url));
            ed.getModel().setDocument(doc.withSources(s));
            target(d).save(ed, "paper", null);
            String bib = new String(load(d + "refs.bib"), "UTF-8");
            assertTrue(bib.indexOf("The Art") > 0, bib);
            assertTrue(bib.startsWith("% refs\n"), bib);
            assertTrue(bib.endsWith("@book{lamport94, author={Leslie Lamport}, title={LaTeX}, year=1994}\n"), bib);
            assertNull(ed.changedBib());
        });
    }

    @Test
    public void unchangedDatabaseIsNotTouchedOnSave() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir();
            PartEditors.DocEditor ed = openPaper(d);
            FileSystemStorage fs = FileSystemStorage.getInstance();
            long before = fs.getLastModified(d + "refs.bib");
            Thread.sleep(1100);
            target(d).save(ed, "paper", null);
            assertArrayEquals(BIB2.getBytes("UTF-8"), load(d + "refs.bib"));
            assertEquals(before, fs.getLastModified(d + "refs.bib"));
        });
    }

    @Test
    public void sourcePaneReparseKeepsTheDatabase() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            String d = dir();
            PartEditors.DocEditor ed = openPaper(d);
            ed.getPane().applySource(TEX.replace("See ", "Read "));
            Document doc = ed.getModel().getDocument();
            String text = doc.toString(Document.Format.TEXT);
            assertTrue(text.indexOf("Read") >= 0, text);
            assertTrue(text.indexOf("TAOCP") >= 0, text);
            assertEquals(2, doc.sources.size());
            assertTrue(MarkupPane.diagnostics(TEX, Document.Format.TEX, doc).isEmpty());
        });
    }
}
