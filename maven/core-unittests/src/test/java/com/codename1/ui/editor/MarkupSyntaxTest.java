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
}
