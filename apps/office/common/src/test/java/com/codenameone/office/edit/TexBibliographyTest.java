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
import org.junit.jupiter.api.Test;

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
}
