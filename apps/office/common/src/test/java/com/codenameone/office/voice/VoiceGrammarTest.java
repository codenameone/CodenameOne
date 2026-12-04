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
package com.codenameone.office.voice;

import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The voice grammar: phrases to commands, numbers in words, and the fallbacks.
public class VoiceGrammarTest {
    private static String p(String said) {
        return VoiceGrammar.parse(said).toString();
    }

    @Test
    public void commonCommandsAcrossEditors() {
        assertEquals("para.style(Heading 1)", p("Make this a heading"));
        assertEquals("para.style(Heading 2)", p("please make that heading two"));
        assertEquals("para.style(Title)", p("make it the title"));
        assertEquals("para.normal", p("make this normal text"));
        assertEquals("format.bold", p("Bold that."));
        assertEquals("format.italic", p("make it italic please"));
        assertEquals("edit.undo", p("Undo"));
        assertEquals("edit.redo", p("redo that"));
        assertEquals("text.newParagraph", p("New paragraph"));
        assertEquals("slide.new", p("add a slide"));
        assertEquals("para.bullets", p("make this a list"));
    }

    @Test
    public void tablesWithDigitsWordsAndMishearings() {
        assertEquals("insert.table(3x4)", p("insert table 3 by 4"));
        assertEquals("insert.table(3x4)", p("Insert table three by four"));
        assertEquals("insert.table(3x4)", p("insert table three by for"));
        assertEquals("insert.table(2x5)", p("add a two by five table"));
        assertEquals("insert.table(3x4)", p("insert table 3x4"));
        assertEquals("insert.table(12x21)", p("create a table with twelve rows and twenty one columns"));
    }

    @Test
    public void columnsRowsAndCells() {
        assertEquals("column.addNamed(Tax)", p("Add a column called Tax"));
        assertEquals("column.addNamed(Sales Tax 2026)", p("ADD a Column NAMED Sales Tax 2026"));
        assertEquals("column.addNamed(sales tax)", p("add column named sales tax"));
        assertEquals("column.insertRight", p("add a column"));
        assertEquals("row.insertBelow", p("insert a row"));
        assertEquals("edit.goTo(B7)", p("go to cell b seven"));
        assertEquals("edit.goTo(AA12)", p("go to AA12"));
    }

    @Test
    public void slidesMoveToTheRightPosition() {
        assertEquals("slide.moveTo(4 3)", p("move slide 4 after 2"));
        assertEquals("slide.moveTo(4 2)", p("move slide four before slide two"));
        assertEquals("slide.moveTo(1 2)", p("move slide one after two"));
        assertEquals("slide.moveTo(3 end)", p("move the third slide to the end"));
    }

    @Test
    public void dictationKeepsCaseAndPunctuation() {
        VoiceAction a = VoiceGrammar.parse("please type Hello, World!");
        assertEquals(VoiceAction.DICTATION, a.getKind());
        assertEquals("Hello, World!", a.getText());
    }

    @Test
    public void unknownPhrasesAreUnmatched() {
        VoiceAction a = VoiceGrammar.parse("summarize the second section");
        assertEquals(VoiceAction.UNMATCHED, a.getKind());
        assertEquals("summarize the second section", a.getText());
        assertEquals(VoiceAction.UNMATCHED, VoiceGrammar.parse("insert table three").getKind());
        assertEquals(VoiceAction.UNMATCHED, VoiceGrammar.parse("make this a heading twelve").getKind());
        assertEquals(VoiceAction.UNMATCHED, VoiceGrammar.parse("").getKind());
    }

    @Test
    public void numberWords() {
        assertArrayEquals(new int[] {21, 2}, VoiceGrammar.number(Arrays.asList("twenty", "one"), 0));
        assertArrayEquals(new int[] {105, 4}, VoiceGrammar.number(Arrays.asList("one", "hundred", "and", "five"), 0));
        assertArrayEquals(new int[] {1200, 4}, VoiceGrammar.number(Arrays.asList("one", "thousand", "two",
                "hundred"), 0));
        assertArrayEquals(new int[] {3, 1}, VoiceGrammar.number(Arrays.asList("third", "slide"), 0));
        assertArrayEquals(new int[] {12, 1}, VoiceGrammar.number(Arrays.asList("twelve", "thirteen"), 0));
        assertArrayEquals(new int[] {40, 1}, VoiceGrammar.number(Arrays.asList("40", "two"), 0));
        assertEquals(0, VoiceGrammar.number(Arrays.asList("by", "four"), 0).length);
    }

    @Test
    public void performRunsCommandsThenFallsBack() {
        final List<String> ran = new ArrayList<String>();
        CommandSet set = new CommandSet();
        set.add(new OfficeCommand("format.bold", "Home", "Font", "Bold", 'b', a -> ran.add("bold")));
        set.add(new OfficeCommand("text.insert", "Home", "Text", "Type", 't', a -> ran.add("type?"))
                .arg("text", v -> {
                    ran.add("type:" + v);
                    return null;
                }));
        assertNull(VoiceControl.perform(VoiceGrammar.parse("bold that"), set, null));
        assertTrue(VoiceControl.perform(VoiceGrammar.parse("undo"), set, null).indexOf("does not apply") >= 0);
        final List<String> asked = new ArrayList<String>();
        assertNull(VoiceControl.perform(VoiceGrammar.parse("summarize this"), set, phrase -> asked.add(phrase)));
        assertNull(VoiceControl.perform(VoiceGrammar.parse("hello there"), set, phrase -> false));
        assertEquals(Arrays.asList("bold", "type:hello there"), ran);
        assertEquals(Arrays.asList("summarize this"), asked);
    }
}
