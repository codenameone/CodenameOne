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

package com.codename1.ui.editor;

import com.codename1.ui.CodeDiagnostic;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MarkupSyntaxTest {
    private static String messages(List<CodeDiagnostic> d) {
        StringBuilder sb = new StringBuilder();
        for (CodeDiagnostic c : d) {
            sb.append(c.getLine()).append(':').append(c.getMessage()).append('\n');
        }
        return sb.toString();
    }

    @Test
    void cleanSourcesHaveNoDiagnostics() {
        assertEquals("", messages(MarkupSyntax.validate("# Title\n\nSome **bold** and `code`.\n\n| a | b |\n| - | - |\n| 1 | 2 |\n", MarkupSyntax.MARKDOWN)));
        assertEquals("", messages(MarkupSyntax.validate(":v: 1\n\n[[top]]\n== Title\n\nUses {v} see <<top>>.\n\n----\ncode {nope}\n----\n", MarkupSyntax.ASCIIDOC)));
    }

    @Test
    void markdownProblems() {
        String m = messages(MarkupSyntax.validate("#Title\n| a | b |\n| 1 |\n[x](y\n```\ncode", MarkupSyntax.MARKDOWN));
        assertTrue(m.contains("1:A heading needs a space"), m);
        assertTrue(m.contains("3:This row has 1 cells"), m);
        assertTrue(m.contains("4:Link is missing"), m);
        assertTrue(m.contains("5:Code block is never closed"), m);
    }

    @Test
    void asciidocProblems() {
        String m = messages(MarkupSyntax.validate("= Doc\n\n=== Skip\n\nUse {undefined}.\n\n<<missing>>\n\n====\nopen", MarkupSyntax.ASCIIDOC));
        assertTrue(m.contains("3:Section level 1 is skipped"), m);
        assertTrue(m.contains("5:Attribute {undefined}"), m);
        assertTrue(m.contains("7:No anchor [[missing]]"), m);
        assertTrue(m.contains("9:Block opened with ===="), m);
    }

    @Test
    void highlighterCarriesListingState() {
        MarkupSyntax.register();
        SyntaxHighlighter h = com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(MarkupSyntax.ASCIIDOC);
        assertNotNull(h);
        SyntaxHighlightResult open = h.tokenize("----", 0);
        SyntaxHighlightResult inside = h.tokenize("== not a heading", open.endState);
        assertEquals(SyntaxToken.STRING, inside.tokens.get(0).kind);
        assertEquals(0, h.tokenize("----", inside.endState).endState);
    }

    @Test
    void aBlockIsClosedOnlyByTheFenceThatOpenedIt() {
        SyntaxHighlighter md = highlighter(MarkupSyntax.MARKDOWN);
        SyntaxHighlighter ad = highlighter(MarkupSyntax.ASCIIDOC);
        assertEquals(0, stateAfter(md, "````", "```", "code", "````"));
        assertNotEquals(0, stateAfter(md, "````", "```"));
        assertNotEquals(0, stateAfter(md, "```", "~~~"));
        assertNotEquals(0, stateAfter(md, "```", "``` java"));
        assertEquals(0, stateAfter(md, "```x``` is a span"));
        assertEquals(0, stateAfter(ad, "----", "....", "----"));
        assertNotEquals(0, stateAfter(ad, "----", "...."));
        assertTrue(MarkupSyntax.validate("````\n```\n````\n", MarkupSyntax.MARKDOWN).isEmpty());
    }

    @Test
    void codeSpansAndEscapesAreNotProse() {
        assertTrue(MarkupSyntax.validate("`**`", MarkupSyntax.MARKDOWN).isEmpty());
        assertTrue(MarkupSyntax.validate("`[x](y`", MarkupSyntax.MARKDOWN).isEmpty());
        assertTrue(MarkupSyntax.validate("``a ` b``", MarkupSyntax.MARKDOWN).isEmpty());
        assertTrue(MarkupSyntax.validate("\\** two stars", MarkupSyntax.MARKDOWN).isEmpty());
        assertEquals(1, MarkupSyntax.validate("**bold", MarkupSyntax.MARKDOWN).size());
        assertEquals(1, MarkupSyntax.validate("`x", MarkupSyntax.MARKDOWN).size());
        assertEquals(1, MarkupSyntax.validate("`c` [x](y", MarkupSyntax.MARKDOWN).size());
    }

    @Test
    void whatACommentHoldsDefinesNothing() {
        assertEquals(2, MarkupSyntax.validate("////\n:hidden: value\n[[dead]]\n////\n{hidden} <<dead>>\n",
                MarkupSyntax.ASCIIDOC).size());
        assertTrue(MarkupSyntax.validate("====\n:shown: value\n[[live]]\n====\n{shown} <<live>>\n",
                MarkupSyntax.ASCIIDOC).isEmpty());
    }

    @Test
    void latexCodeIsReadAsWritten() {
        // each by itself: together the two braces would balance
        assertTrue(LatexSyntax.validate("\\verb|{|", null).isEmpty());
        assertTrue(LatexSyntax.validate("\\verb*+}+", null).isEmpty());
        LatexSyntax.register();
        SyntaxHighlighter tex = highlighter(LatexSyntax.LATEX);
        assertEquals(0, stateAfter(tex, "\\verb|$|"));
        assertNotEquals(0, stateAfter(tex, "\\begin{lstlisting}", "\\end{verbatim}"));
        assertEquals(0, stateAfter(tex, "\\begin{lstlisting}", "\\end{verbatim} $", "\\end{lstlisting}"));
        int end = 0;
        for (SyntaxToken k : tex.tokenize("\\alpha \\]", 0).tokens) {
            assertTrue(k.start >= end, "tokens do not overlap");
            end = k.start + k.length;
        }
    }

    @Test
    void aCitationWithAPageIsChecked() {
        java.util.List<String> none = new java.util.ArrayList<String>();
        assertEquals(1, LatexSyntax.validate("\\cite{missing}", none).size());
        assertEquals(1, LatexSyntax.validate("\\cite[p. 2]{missing}", none).size());
        assertEquals(1, LatexSyntax.validate("\\citep*[see][p. 2] {missing}", none).size());
    }

    private static SyntaxHighlighter highlighter(String language) {
        MarkupSyntax.register();
        return com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(language);
    }

    private static int stateAfter(SyntaxHighlighter h, String... lines) {
        int state = 0;
        for (String l : lines) {
            state = h.tokenize(l, state).endState;
        }
        return state;
    }

    @Test
    void validSourcesThatLookBrokenAreNot() {
        assertEquals("", messages(MarkupSyntax.validate("a\n\n***\n\nb", MarkupSyntax.MARKDOWN)));
        assertEquals("", messages(MarkupSyntax.validate("```java\nint a = {nope};\n```\n", MarkupSyntax.ASCIIDOC)));
        assertEquals("", messages(MarkupSyntax.validate("Shift `a << b` here.\n\n<<<\n", MarkupSyntax.ASCIIDOC)));
        assertEquals("", messages(LatexSyntax.validate("\\url{https://example.com/a%20b}", null)));
        assertEquals("", messages(LatexSyntax.validate("\\href{https://example.com/a%20b}{text}", null)));
        // and what is broken still says so
        assertTrue(messages(MarkupSyntax.validate("a ** b", MarkupSyntax.MARKDOWN)).contains("Unclosed bold"));
        assertTrue(messages(MarkupSyntax.validate("```java\nint a;", MarkupSyntax.ASCIIDOC)).contains("never closed"));
        assertTrue(messages(MarkupSyntax.validate("see <<top", MarkupSyntax.ASCIIDOC)).contains("Cross reference"));
        assertEquals(1, LatexSyntax.validate("\\url{a%20b", null).size());
    }

    @Test
    void theHighlightersReadThemTheSameWay() {
        MarkupSyntax.register();
        SyntaxHighlighter h = com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(MarkupSyntax.ASCIIDOC);
        SyntaxHighlightResult open = h.tokenize("```java", 0);
        assertTrue(open.endState != 0);
        assertEquals(open.endState, h.tokenize("----", open.endState).endState, "another fence is code in it");
        assertEquals(0, h.tokenize("```", open.endState).endState);
        LatexSyntax.register();
        h = com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(LatexSyntax.LATEX);
        for (SyntaxToken t : h.tokenize("\\url{a%20b} text", 0).tokens) {
            assertTrue(t.kind != SyntaxToken.COMMENT);
        }
    }

    private static String markdown(String s) {
        return messages(MarkupSyntax.validate(s, MarkupSyntax.MARKDOWN));
    }

    private static String asciidoc(String s) {
        return messages(MarkupSyntax.validate(s, MarkupSyntax.ASCIIDOC));
    }

    @Test
    void aSpanMayEndOnALaterLineOfItsParagraph() {
        assertEquals("", markdown("**one\nand two**"));
        assertEquals("", markdown("`one\nand two`"));
        assertEquals("", markdown("[a](b\n\"title\")"));
        assertEquals("", asciidoc("a `span\nof two` lines"));
        String m = markdown("a **b\n\nc** d");
        assertTrue(m.contains("1:Unclosed bold") && m.contains("3:Unclosed bold"), "two paragraphs: " + m);
        m = markdown("- a `b\n- c` d");
        assertTrue(m.contains("1:Unclosed code") && m.contains("2:Unclosed code"), "two items: " + m);
    }

    @Test
    void everyLinkOfALineIsChecked() {
        assertTrue(markdown("[a](b) and [c](d").contains("Link is missing"));
        assertEquals("", markdown("[a](b) and [c](d)"));
    }

    @Test
    void proseInABlockIsChecked() {
        assertTrue(asciidoc("====\nSee <<missing\n====").contains("2:Cross reference"));
        assertTrue(asciidoc("****\n====\nUse {nope}\n====\n****").contains("3:Attribute {nope}"));
        assertEquals("", asciidoc("====\n----\n<<not {this}\n----\n====\n"));
        assertTrue(asciidoc("****\n====\na\n****").contains("2:Block opened with ===="), "the inner one is not closed");
    }

    @Test
    void theProblemsAreInLineOrder() {
        String m = asciidoc("|===\n| a | b\n| a | b | c");
        assertTrue(m.indexOf("1:Block opened") == 0 && m.indexOf("3:This row") > 0, m);
    }

    @Test
    void aSectionIsReferredToByItsTitleOrTheIdMadeOfIt() {
        assertEquals("", asciidoc("== My Section, 2nd-part!\n\n<<_my_section_2nd_part>> <<My Section, 2nd-part!>>"
                .replace(" <<My Section, 2nd-part!>>", "")));
        assertEquals("", asciidoc("== My Section\n\n<<My Section>>"));
        assertEquals("", asciidoc("== Same\n\n== Same\n\n<<_same>> <<_same_2>>"));
        assertEquals("", asciidoc(":idprefix:\n:idseparator: -\n\n== My Section\n\n<<my-section>>"));
        assertTrue(asciidoc(":sectids!:\n\n== My Section\n\n<<_my_section>>").contains("No anchor"));
        assertTrue(asciidoc("[[own]]\n== My Section\n\n<<_my_section>>").contains("No anchor"), "it has another id");
        assertEquals("", asciidoc("* [[[ref]]] A book\n\n<<ref>>"));
    }

    @Test
    void aCodeSpanEndsAtAsManyBackticks() {
        SyntaxHighlightResult r = highlighter(MarkupSyntax.MARKDOWN).tokenize("x ``a ` b`` y", 0);
        assertEquals(1, r.tokens.size());
        assertEquals(2, r.tokens.get(0).start);
        assertEquals(9, r.tokens.get(0).length);
    }

    @Test
    void backticksThatNeverMatchAreReadOnce() {
        StringBuilder b = new StringBuilder();
        for (int i = 1; i < 1500; i++) {
            for (int k = 0; k < i; k++) {
                b.append('`');
            }
            b.append(' ');
        }
        final String line = b.toString();
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> {
            markdown(line);
            highlighter(MarkupSyntax.MARKDOWN).tokenize(line, 0);
        });
    }

    @Test
    void aFormulaRightAfterAnotherIsOneOfItsOwn() {
        LatexSyntax.register();
        SyntaxHighlighter h = highlighter(LatexSyntax.LATEX);
        assertEquals(0, stateAfter(h, "$x$$y$"));
        assertEquals(0, stateAfter(h, "$$x$$"));
        assertEquals(0, stateAfter(h, "$$ a", "\\text{$b$} c $$"));
        assertTrue(stateAfter(h, "$$ a") != stateAfter(h, "$ a"));
    }

    @Test
    void aListingIsReferredToByItsLabelOption() {
        String code = "[language=C, caption={a, b}, label={lst:x}]\nint a[1];\n\\end{lstlisting}\n\\ref{lst:x}";
        assertEquals("", messages(LatexSyntax.validate("\\begin{lstlisting}" + code, null)));
        assertEquals("", messages(LatexSyntax.validate("\\begin{lstlisting}" + code.replace("{lst:x}]", "lst:x]"), null)));
        assertEquals(1, LatexSyntax.validate("\\begin{lstlisting}\n[label=lst:x]\n\\end{lstlisting}\\ref{lst:x}", null).size(),
                "the code itself names nothing");
        assertEquals(0, LatexSyntax.validate("\\citestyle{plain}", java.util.Arrays.asList("a")).size());
        assertEquals(1, LatexSyntax.validate("\\citep{plain}", java.util.Arrays.asList("a")).size());
    }

    @Test
    void anEscapedBraceGroupsNothing() {
        assertEquals("", messages(LatexSyntax.validate(
                "\\begin{lstlisting}[caption={A \\{ brace},label=lst:x]\ncode\n\\end{lstlisting}\\ref{lst:x}", null)));
    }

    @Test
    void aRuleEndsTheParagraphAboveIt() {
        for (String rule : new String[] {"---", "===", "-", "___", "- - -", "* * *", "***"}) {
            assertEquals(2, MarkupSyntax.validate("`one\n" + rule + "\ntwo`", MarkupSyntax.MARKDOWN).size(), rule);
            assertEquals(0, MarkupSyntax.validate("`one`\n" + rule + "\ntwo", MarkupSyntax.MARKDOWN).size(), rule);
        }
        assertEquals(0, MarkupSyntax.validate("`one\n_ _\ntwo`", MarkupSyntax.MARKDOWN).size(), "no rule");
        assertEquals(0, MarkupSyntax.validate("`one\n    ---\ntwo`", MarkupSyntax.MARKDOWN).size(), "indented, it goes on");
    }

    @Test
    void anAttributeInATitleIsInItsId() {
        String doc = ":product: Acme\n\n== {product} Guide\n\n";
        assertEquals("", asciidoc(doc + "<<_acme_guide>> <<Acme Guide>>"));
        assertEquals(1, MarkupSyntax.validate(doc + "<<_product_guide>>", MarkupSyntax.ASCIIDOC).size());
        assertEquals("", asciidoc(":a: One\n:b: {a} Two\n\n== {b}\n\n:a: Six\n\n== {a}\n\n<<_one_two>> <<_six>>"),
                "as it stands at the title");
    }
}
