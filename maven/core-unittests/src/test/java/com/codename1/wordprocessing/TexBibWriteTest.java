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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.editor.LatexSyntax;
import com.codename1.ui.editor.SyntaxHighlightResult;
import com.codename1.ui.editor.SyntaxToken;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The BibTeX database written back, LaTeX commands the model has no word for kept through
/// an edit, and the LaTeX highlighter and diagnostics.
class TexBibWriteTest extends UITestBase {

    static final String BIB = "% my refs\n@article{knuth84,\n  author = {Donald Knuth},\n"
            + "  title = {Literate Programming},\n  journal = {The Computer Journal},\n"
            + "  volume = {27},\n  year = {1984}\n}\n\n@book{lamport94, author={Leslie Lamport},"
            + " title={LaTeX}, publisher={Addison-Wesley}, year=1994}\n";

    static final String TEX = "\\documentclass{article}\n\\begin{document}\n"
            + "\\part{Overview}\n\n\\section*{Preface}\n\nSee \\cite{knuth84}.\n\n"
            + "\\bibliographystyle{alpha}\n\\bibliography{refs}\n\\end{document}\n";

    @Test
    void unchangedSourcesWriteTheDatabaseBackByteForByte() {
        Document d = Document.fromTex(TEX, BIB, null);
        assertEquals(2, d.sources.size());
        assertSame(BIB, d.toBib(BIB));
    }

    @Test
    void newSourceIsAppendedAndEditedOneRewrittenInPlace() {
        Document d = Document.fromTex(TEX, BIB, null);
        List<Source> s = new ArrayList<Source>(d.sources);
        s.set(0, new Source("knuth84", Source.ARTICLE, "Donald E. Knuth", "Literate Programming",
                "1984", "The Computer Journal", ""));
        s.add(new Source("new1", Source.BOOK, "A. Writer", "A Book", "2020", "Pub", ""));
        String out = d.withSources(s).toBib(BIB);
        assertTrue(out.startsWith("% my refs\n@article{knuth84,\n  author = {Donald E. Knuth}"), out);
        assertTrue(out.indexOf("volume = {27}") > 0, out);
        assertTrue(out.indexOf("@book{lamport94, author={Leslie Lamport}, title={LaTeX}") > 0, out);
        assertTrue(out.endsWith("@book{new1,\n  author = {A. Writer},\n  title = {A Book},\n"
                + "  publisher = {Pub},\n  year = {2020}\n}\n"), out);
    }

    @Test
    void partStarredHeadingAndBibliographyNameSurviveAnEdit() {
        Document d = Document.fromTex(TEX, BIB, null);
        List<Block> blocks = new ArrayList<Block>();
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                String t = p.text.plainText();
                if ("Overview".equals(t) || "Preface".equals(t) || "Bibliography".equals(p.style)) {
                    b = p.withText(RichText.of(t + " X"));
                }
            }
            blocks.add(b);
        }
        String out = d.withBlocks(blocks).toString(Document.Format.TEX);
        assertTrue(out.indexOf("\\part{Overview X}") >= 0, out);
        assertTrue(out.indexOf("\\section*{Preface X}") >= 0, out);
        assertTrue(out.indexOf("\\bibliographystyle{alpha}\n\\bibliography{refs}") >= 0, out);
    }

    @Test
    void latexHighlighting() {
        SyntaxHighlightResult r = new LatexSyntaxProbe().tokenize("\\begin{eq} $x$ % c", 0);
        List<Integer> kinds = new ArrayList<Integer>();
        for (SyntaxToken t : r.tokens) {
            kinds.add(t.kind);
        }
        assertTrue(kinds.contains(SyntaxToken.KEYWORD), kinds.toString());
        assertTrue(kinds.contains(SyntaxToken.TYPE), kinds.toString());
        assertTrue(kinds.contains(SyntaxToken.STRING), kinds.toString());
        assertTrue(kinds.contains(SyntaxToken.COMMENT), kinds.toString());
        assertEquals(1, new LatexSyntaxProbe().tokenize("\\[ a +", 0).endState);
    }

    @Test
    void latexDiagnostics() {
        String src = "\\section{A}\\label{a}\n\\begin{itemize}\n\\item {x\n\\end{enumerate}\n"
                + "\\ref{a} \\ref{b} \\cite{k1,k2}\n";
        List<CodeDiagnostic> ds = LatexSyntax.validate(src, Arrays.asList("k1"));
        StringBuilder all = new StringBuilder();
        for (CodeDiagnostic d : ds) {
            all.append(d.getMessage()).append('|');
        }
        String s = all.toString();
        assertTrue(s.indexOf("closes \\begin{itemize}") >= 0, s);
        assertTrue(s.indexOf("Unclosed brace") >= 0, s);
        assertTrue(s.indexOf("label{b}") >= 0 && s.indexOf("label{a}") < 0, s);
        assertTrue(s.indexOf("k2") >= 0 && s.indexOf("k1 ") < 0, s);
        assertEquals(4, ds.size(), s);
    }

    // the highlighter through its registered instance
    static final class LatexSyntaxProbe {
        SyntaxHighlightResult tokenize(String line, int state) {
            LatexSyntax.register();
            return com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(LatexSyntax.LATEX).tokenize(line, state);
        }
    }
}
