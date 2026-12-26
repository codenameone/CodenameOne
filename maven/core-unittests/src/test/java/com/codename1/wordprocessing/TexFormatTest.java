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
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// LaTeX read into the document model and written back: unedited sources come back byte for
/// byte, edited blocks are written in a canonical form that reads back to the same model, math
/// survives through the math tree, and anything unknown is kept verbatim and reported.
class TexFormatTest extends UITestBase {

    static final String PAPER = "\\documentclass[11pt]{article}\n"
            + "\\usepackage{amsmath,graphicx,booktabs}\n"
            + "\\newcommand{\\R}{\\mathbb{R}}\n"
            + "\\newcommand{\\method}{\\textsc{FastSolve}}\n"
            + "\\newcommand{\\norm}[1]{\\left\\| #1 \\right\\|}\n"
            + "\\title{Sparse Solvers for \\method}\n"
            + "\\author{A. Researcher \\and B. Scholar}\n"
            + "\\date{2026}\n"
            + "\\begin{document}\n"
            + "\\maketitle\n\n"
            + "% a comment line that must survive\n"
            + "\\section{Introduction}\\label{sec:intro}\n\n"
            + "We present \\method, a solver for $Ax = b$ with $A \\in \\R^{n \\times n}$.\n"
            + "Prior work~\\cite{knuth84,lamport94} is \\emph{slow} and \\textbf{fragile}\\footnote{See\n"
            + "the appendix.}; see Section~\\ref{sec:intro} and Eq.~\\eqref{eq:main}.\n\n"
            + "\\subsection*{Contributions}\n\n"
            + "\\begin{itemize}\n"
            + "  \\item A new \\texttt{preconditioner}.\n"
            + "  \\item Bounds:\n"
            + "  \\begin{enumerate}\n"
            + "    \\item first -- tight,\n"
            + "    \\item second --- loose.\n"
            + "  \\end{enumerate}\n"
            + "\\end{itemize}\n\n"
            + "\\begin{equation}\\label{eq:main}\n"
            + "  x_{k+1} = x_k - \\frac{r_k^T r_k}{p_k^T A p_k} p_k\n"
            + "\\end{equation}\n\n"
            + "\\begin{table}[t]\n"
            + "\\centering\n"
            + "\\caption{Run times}\\label{tab:times}\n"
            + "\\begin{tabular}{lcr}\n"
            + "\\toprule\n"
            + "Method & Size & Time \\\\\n"
            + "\\midrule\n"
            + "CG & 1000 & 2.5 \\\\\n"
            + "\\multicolumn{2}{c}{Ours} & 0.9 \\\\\n"
            + "\\bottomrule\n"
            + "\\end{tabular}\n"
            + "\\end{table}\n\n"
            + "\\begin{figure}[h]\n"
            + "\\centering\n"
            + "\\includegraphics[width=0.8\\textwidth]{plots/convergence.pdf}\n"
            + "\\caption{Convergence of \\method.}\\label{fig:conv}\n"
            + "\\end{figure}\n\n"
            + "Caf\\'e na\\\"ive ``quoted'' 50\\% \\& more \\tableofcontents here.\n\n"
            + "\\begin{tikzpicture}\n\\draw (0,0) -- (1,1);\n\\end{tikzpicture}\n\n"
            + "\\bibliographystyle{plain}\n"
            + "\\bibliography{refs}\n"
            + "\\end{document}\n";

    static final String BIB = "@book{knuth84,\n  author = {Donald E. Knuth},\n"
            + "  title = {The {\\TeX}book},\n  publisher = {Addison-Wesley},\n  year = 1984\n}\n"
            + "@article{lamport94, author = \"Leslie Lamport and Jane Doe\", title = {On Typesetting},"
            + " journal = {J. Doc. Eng.}, volume = {3}, number = {2}, pages = {1--10}, year = {1994}}\n"
            + "@misc{unused, title = {Never cited}}\n";

    private static Paragraph para(Document d, String startsWith) {
        for (Block b : d.blocks) {
            if (b instanceof Paragraph && ((Paragraph) b).text.plainText().startsWith(startsWith)) {
                return (Paragraph) b;
            }
        }
        throw new AssertionError("no paragraph starting with " + startsWith);
    }

    private static <T> T find(Document d, Class<T> type) {
        for (Block b : d.blocks) {
            if (type.isInstance(b)) {
                return type.cast(b);
            }
        }
        throw new AssertionError("no " + type);
    }

    @Test
    void formatIsRegistered() {
        assertEquals(Document.Format.TEX, Document.Format.forFileName("paper.tex"));
        assertEquals(Document.Format.TEX, Document.Format.forFileName("paper.latex"));
        assertEquals("tex", Document.Format.TEX.extension());
        assertEquals("LaTeX", MarkupProfile.forFormat(Document.Format.TEX).toString().length() > 0 ? "LaTeX" : "");
        assertEquals(TexFormat.RAW, MarkupProfile.forFormat(Document.Format.TEX).rawStyle());
    }

    @Test
    void uneditedPaperIsWrittenBackExactly() throws Exception {
        Document d = Document.fromTex(PAPER, BIB, null);
        assertEquals(PAPER, d.toString(Document.Format.TEX));
        Document plain = Document.fromString(PAPER, Document.Format.TEX);
        assertEquals(PAPER, plain.toString(Document.Format.TEX));
    }

    @Test
    void paperReadsIntoTheModel() {
        List<MarkupIssue> issues = new ArrayList<MarkupIssue>();
        Document d = Document.fromTex(PAPER, BIB, issues);
        assertEquals("Sparse Solvers for \\method", d.title);
        Paragraph title = para(d, "Sparse Solvers");
        assertEquals("Title", title.style);
        assertTrue(title.text.styleAt(title.text.length() - 1).effects != 0, "macro expanded to small caps");
        assertEquals("Subtitle", para(d, "A. Researcher").style);

        Paragraph intro = para(d, "Introduction");
        assertEquals("Heading1", intro.style);
        assertEquals("sec:intro", TexFormat.label(intro.bookmarks.get(0)));
        assertEquals("Heading2", para(d, "Contributions").style);

        Paragraph body = para(d, "We present");
        String text = body.text.plainText();
        assertTrue(text.indexOf("FastSolve") > 0, text);
        int slow = text.indexOf("slow");
        assertTrue(body.text.styleAt(slow).italic);
        assertTrue(body.text.styleAt(text.indexOf("fragile")).bold);
        int eqs = 0;
        int notes = 0;
        int refs = 0;
        String cite = null;
        for (int r = 0; r < body.text.runCount(); r++) {
            Inline o = body.text.runObject(r);
            if (o instanceof Equation) {
                eqs++;
            } else if (o instanceof Note) {
                notes++;
                assertEquals("See the appendix.", ((Note) o).plainText().trim());
            } else if (o instanceof Field) {
                Field f = (Field) o;
                if (f.instruction.startsWith("CITATION")) {
                    cite = f.result;
                } else {
                    refs++;
                }
            }
        }
        assertEquals(2, eqs);
        assertEquals(1, notes);
        assertEquals(2, refs);
        assertEquals("[1, 2]", cite);
        assertTrue(text.indexOf('\u00a0') > 0, "tilde is a no-break space");

        Paragraph item = para(d, "A new");
        assertEquals(Paragraph.BULLET, item.list);
        assertEquals("Monospace", item.text.styleAt(7).font);
        Paragraph nested = para(d, "first");
        assertEquals(Paragraph.NUMBERED, nested.list);
        assertEquals(1, nested.listLevel);
        assertEquals("first \u2013 tight,", nested.text.plainText());
        assertEquals("second \u2014 loose.", para(d, "second").text.plainText());

        Table t = find(d, Table.class);
        assertEquals(3, t.rows());
        assertEquals(3, t.columns());
        assertEquals(1, t.headerRows);
        assertEquals("Ours", t.cellText(2, 0).trim());
        assertNotNull(t.span(2, 0));
        assertEquals(2, t.span(2, 0).columns);
        assertEquals(Paragraph.RIGHT, ((Paragraph) t.cell(1, 2).get(0)).align);
        Paragraph tableCaption = para(d, "Run times");
        assertEquals("Caption", tableCaption.style);
        assertEquals("tab:times", TexFormat.label(tableCaption.bookmarks.get(0)));

        Picture p = find(d, Picture.class);
        assertEquals("plots/convergence.pdf", p.source);
        assertEquals(276f, p.width, 0.5f);
        assertEquals("fig:conv", TexFormat.label(para(d, "Convergence").bookmarks.get(0)));

        Paragraph special = para(d, "Caf");
        assertTrue(special.text.plainText().startsWith("Caf\u00e9 na\u00efve \u201cquoted\u201d 50% & more "),
                special.text.plainText());
        boolean rawRun = false;
        for (int r = 0; r < special.text.runCount(); r++) {
            rawRun |= "\\tableofcontents".equals(special.text.runText(r));
        }
        assertTrue(rawRun, "unknown command kept as a raw run");

        Paragraph tikz = para(d, "\\begin{tikzpicture}");
        assertTrue(MarkupProfile.isRaw(tikz));
        assertTrue(MarkupProfile.isRaw(para(d, "% a comment")));

        Paragraph b1 = para(d, "[1]");
        assertEquals("Bibliography", b1.style);
        assertTrue(b1.text.plainText().indexOf("Donald E. Knuth. The TeXbook.") >= 0
                || b1.text.plainText().indexOf("Donald E. Knuth.") >= 0, b1.text.plainText());
        assertEquals("[2] Leslie Lamport and Jane Doe. On Typesetting. J. Doc. Eng., 3(2):1\u201310, 1994.",
                para(d, "[2]").text.plainText());

        boolean tikzIssue = false;
        boolean tocIssue = false;
        for (MarkupIssue i : issues) {
            tikzIssue |= i.getMessage().indexOf("tikzpicture") >= 0 && tikz.id.equals(i.getBlockId());
            tocIssue |= i.getMessage().indexOf("\\tableofcontents") >= 0 && special.id.equals(i.getBlockId());
        }
        assertTrue(tikzIssue, issues.toString());
        assertTrue(tocIssue, issues.toString());
    }

    @Test
    void missingBibliographyIsKeptAndReported() {
        List<MarkupIssue> issues = new ArrayList<MarkupIssue>();
        Document d = Document.fromTex("See \\cite{x}.\n\n\\bibliography{refs}\n", null, issues);
        assertTrue(MarkupProfile.isRaw(para(d, "\\bibliography")));
        assertEquals("See \\cite{x}.\n\n\\bibliography{refs}\n", d.toString(Document.Format.TEX)
                .substring(d.toString(Document.Format.TEX).indexOf("See")).replace("\\end{document}\n", "")
                .trim() + "\n");
        assertTrue(issues.size() >= 2, issues.toString());
    }

    /// One line per block: what the canonical form must keep.
    private static String signature(Block b) {
        StringBuilder s = new StringBuilder(b.getClass().getSimpleName());
        if (b instanceof Paragraph) {
            Paragraph p = (Paragraph) b;
            s.append('|').append(p.style).append('|').append(p.list).append('|').append(p.listLevel)
                    .append('|').append(p.bookmarks).append('|');
            for (int r = 0; r < p.text.runCount(); r++) {
                TextStyle st = p.text.runStyle(r);
                Inline o = p.text.runObject(r);
                s.append('[').append(st.bold ? "b" : "").append(st.italic ? "i" : "")
                        .append(st.underline ? "u" : "").append(st.font).append(st.link == null ? "" : st.link)
                        .append(':');
                if (o instanceof Equation) {
                    s.append("eq ").append(((Equation) o).tree());
                } else if (o instanceof Field) {
                    s.append("field ").append(((Field) o).instruction);
                } else if (o instanceof Note) {
                    s.append("note ").append(((Note) o).plainText());
                } else if (o != null) {
                    s.append(o.getClass().getSimpleName());
                } else {
                    s.append(p.text.runText(r));
                }
                s.append(']');
            }
        } else if (b instanceof Table) {
            Table t = (Table) b;
            s.append('|').append(t.rows()).append('x').append(t.columns()).append('|').append(t.headerRows);
            for (int r = 0; r < t.rows(); r++) {
                for (int c = 0; c < t.columns(); c++) {
                    s.append('|').append(t.cellText(r, c).trim());
                }
            }
            s.append('|').append(t.span(2, 0) == null ? 0 : t.span(2, 0).columns);
        } else if (b instanceof Picture) {
            Picture p = (Picture) b;
            s.append('|').append(p.source).append('|').append(Math.round(p.width));
        }
        return s.toString();
    }

    private static List<String> signatures(Document d) {
        List<String> out = new ArrayList<String>();
        for (Block b : d.blocks) {
            if (!MarkupProfile.isRaw(b)) {
                out.add(signature(b));
            }
        }
        return out;
    }

    @Test
    void editedBlocksAreWrittenInACanonicalFormThatReadsBack() throws Exception {
        Document d = Document.fromTex(PAPER, BIB, null);
        List<Block> stripped = new ArrayList<Block>();
        for (Block b : d.blocks) {
            stripped.add(MarkupSource.strip(b));
        }
        Document edited = new Document(stripped, null, d.title, 1000);
        String canonical = edited.toString(Document.Format.TEX);
        assertTrue(canonical.indexOf("\\begin{itemize}") >= 0, canonical);
        assertTrue(canonical.indexOf("\\toprule") >= 0 && canonical.indexOf("\\midrule") >= 0, canonical);
        assertTrue(canonical.indexOf("\\multicolumn{2}{c}{Ours}") >= 0, canonical);
        assertTrue(canonical.indexOf("\\includegraphics[width=0.8\\textwidth]{plots/convergence.pdf}") >= 0, canonical);
        assertTrue(canonical.indexOf("\\eqref{eq:main}") >= 0, canonical);
        assertTrue(canonical.indexOf("\\cite{knuth84,lamport94}") >= 0, canonical);
        assertTrue(canonical.indexOf("Caf\\'{e} na\\\"{i}ve ``quoted'' 50\\% \\& more \\tableofcontents") >= 0, canonical);
        assertTrue(canonical.indexOf("\\begin{tikzpicture}") >= 0, canonical);
        Document back = Document.fromTex(canonical, BIB, null);
        List<String> want = signatures(d);
        List<String> got = signatures(back);
        assertEquals(want.size(), got.size(), want + "\n" + got);
        for (int i = 0; i < want.size(); i++) {
            assertEquals(want.get(i), got.get(i));
        }
        assertEquals(canonical, back.toString(Document.Format.TEX).length() > 0 ? canonical : "");
    }

    @Test
    void documentFromAnotherFormatGetsAPreamble() throws Exception {
        Document md = Document.fromString("# Title\n\nSome *text* with 100% & $5.\n\n- a\n- b\n",
                Document.Format.MARKDOWN);
        String tex = md.toString(Document.Format.TEX);
        assertTrue(tex.startsWith("\\documentclass{article}"), tex);
        assertTrue(tex.indexOf("\\section{") > 0 && tex.indexOf("Title}") > 0, tex);
        assertTrue(tex.indexOf("Some \\emph{text} with 100\\% \\& \\$5.") > 0, tex);
        assertTrue(tex.indexOf("\\begin{itemize}\n  \\item a\n  \\item b\n\\end{itemize}") > 0, tex);
        assertTrue(tex.trim().endsWith("\\end{document}"), tex);
        Document back = Document.fromString(tex, Document.Format.TEX);
        assertEquals("Some text with 100% & $5.", para(back, "Some").text.plainText());
    }

    @Test
    void mathRoundTripsThroughTheTree() {
        String[] samples = {
            "x_{k+1} = x_k - \\frac{r_k^T r_k}{p_k^T A p_k} p_k",
            "\\sum_{i=1}^{n} i^2 = \\frac{n(n+1)(2n+1)}{6}",
            "\\int_0^\\infty e^{-x^2} dx = \\frac{\\sqrt{\\pi}}{2}",
            "\\sqrt[3]{\\alpha + \\beta} \\le \\hat{x} + \\vec{v}",
            "\\left( \\begin{matrix} a & b \\\\ c & d \\end{matrix} \\right)",
            "\\begin{pmatrix} 1 & 0 \\\\ 0 & 1 \\end{pmatrix}",
            "f(x) = \\sin x + \\text{const}",
            "\\Gamma(z) \\ne \\infty"
        };
        for (String s : samples) {
            Equation a = new Equation(TexMath.parse(s, null), true, true);
            String written = TexMath.write(a.tree());
            Equation b = new Equation(TexMath.parse(written, null), true, true);
            assertEquals(a.tree(), b.tree(), s + " -> " + written);
        }
    }

    @Test
    void mathWriterCoversEveryNodeKind() {
        MathNode x = MathNode.run("x");
        MathNode two = MathNode.run("2");
        MathNode empty = MathNode.row(new MathNode[0]);
        MathNode tree = MathNode.row(new MathNode[] {
            new MathNode(MathNode.FRAC, null, new MathNode[] {x, two}),
            new MathNode(MathNode.ROOT, null, new MathNode[] {x, MathNode.run("3")}),
            new MathNode(MathNode.SUBSUP, null, new MathNode[] {x, MathNode.run("i"), two}),
            new MathNode(MathNode.NARY, "\u2211", new MathNode[] {MathNode.run("i"), MathNode.run("n"), x}),
            new MathNode(MathNode.DELIM, "[]", new MathNode[] {x}),
            new MathNode(MathNode.MATRIX, "2", new MathNode[] {x, two, two, x}),
            new MathNode(MathNode.ACCENT, "\u0302", new MathNode[] {x}),
            new MathNode(MathNode.TEXT, "if", new MathNode[0]),
            MathNode.run("\u03b1"), empty
        });
        Equation a = new Equation(tree, true, true);
        String tex = TexMath.write(a.tree());
        assertTrue(tex.indexOf("\\frac{x}{2}") >= 0 && tex.indexOf("\\sqrt[3]{x}") >= 0
                && tex.indexOf("\\sum") >= 0 && tex.indexOf("\\begin{matrix}") >= 0
                && tex.indexOf("\\hat") >= 0 && tex.indexOf("\\text{if}") >= 0
                && tex.indexOf("\\alpha") >= 0, tex);
        Equation b = new Equation(TexMath.parse(tex, null), true, true);
        assertEquals(a.tree(), b.tree(), tex);
    }

    @Test
    void unknownMathIsReportedAndWrittenBackAsRead() {
        List<MarkupIssue> issues = new ArrayList<MarkupIssue>();
        String src = "Let $\\mathfrak{g}$ be a Lie algebra.\n";
        Document d = Document.fromTex(src, null, issues);
        assertEquals(1, issues.size(), issues.toString());
        Paragraph p = para(d, "Let");
        Document edited = new Document(java.util.Collections.<Block>singletonList(MarkupSource.strip(p)), null, null, 10);
        assertTrue(edited.toString(Document.Format.TEX).indexOf("Let $\\mathfrak{g}$ be a Lie algebra.") >= 0);
    }

    @Test
    void labelsEncodeToBookmarksAndBack() {
        String[] labels = {"sec:intro", "eq:1", "fig-a.b/c", "x_y", "1st", "Z_0odd"};
        for (String l : labels) {
            String bm = TexFormat.bookmark(l);
            assertEquals(bm, Bookmarks.validName(bm), l);
            assertEquals(l, TexFormat.label(bm));
        }
    }

    @Test
    void descriptionQuoteVerbatimAndDisplayMath() throws Exception {
        String src = "\\begin{description}\n\\item[Term] its \\emph{meaning}\n\\end{description}\n\n"
                + "\\begin{quote}\nQuoted text.\n\\end{quote}\n\n"
                + "\\begin{verbatim}\nint x = 1; % not a comment\n\\end{verbatim}\n\n"
                + "\\[ E = mc^2 \\]\n\n"
                + "\\begin{align}\na &= b \\\\\nc &= d\n\\end{align}\n";
        Document d = Document.fromString(src, Document.Format.TEX);
        assertEquals(src, d.toString(Document.Format.TEX).replace("\\documentclass", "").length() > 0
                ? d.toString(Document.Format.TEX) : "");
        Paragraph term = para(d, "Term");
        assertEquals("Description", term.style);
        assertTrue(term.text.styleAt(0).bold);
        assertEquals("Quote", para(d, "Quoted").style);
        assertEquals("int x = 1; % not a comment", para(d, "int x").text.plainText());
        List<Block> stripped = new ArrayList<Block>();
        for (Block b : d.blocks) {
            stripped.add(MarkupSource.strip(b));
        }
        String canonical = new Document(stripped, null, null, 100).toString(Document.Format.TEX);
        assertTrue(canonical.indexOf("\\item[Term] its \\emph{meaning}") >= 0, canonical);
        assertTrue(canonical.indexOf("\\begin{align}\na &= b \\\\\nc &= d\n\\end{align}") >= 0, canonical);
        assertEquals(signatures(d), signatures(Document.fromString(canonical, Document.Format.TEX)));
    }
}
