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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InputMaskTest extends UITestBase {

    @Test
    void formatsUnmasksAndIsIdempotent() {
        InputMask m = new InputMask("(999) 999-9999");
        assertEquals("(555) 123-4567", m.apply("5551234567"));
        assertEquals("(555) 123-4567", m.apply("(555) 123-4567"));
        assertEquals("(555) 12", m.apply("55512"));
        assertEquals("(555", m.apply("555"));
        assertEquals("(55", m.apply("5x5"));
        assertEquals("5551234567", m.unmask("(555) 123-4567"));
        assertTrue(m.isComplete("5551234567"));
        assertFalse(m.isComplete("555"));
        assertEquals("(555) 123-4567", m.apply("55512345678999"));
    }

    @Test
    void lettersAndEscapes() {
        InputMask postal = new InputMask("a9a 9a9");
        assertEquals("K1A 0B1", postal.apply("K1A0B1"));
        InputMask esc = new InputMask("\\9-99");
        assertEquals("9-12", esc.apply("12"));
        assertEquals(4, esc.getLength());
    }

    @FormTest
    void textFieldReformatsOnSetText() {
        TextField tf = new TextField();
        tf.setInputMask(new InputMask("99/99"));
        tf.setText("1226");
        assertEquals("12/26", tf.getText());
        tf.setInputMask(null);
        tf.setText("1226");
        assertEquals("1226", tf.getText());
    }

    @FormTest
    void typingDigitByDigitKeepsOrderAcrossLiterals() {
        TextField tf = new TextField();
        tf.setInputMask(new InputMask("(999) 999-9999"));
        tf.setCursorPosition(0);
        String digits = "5551234567";
        for (int i = 0; i < digits.length(); i++) {
            tf.insertChars(String.valueOf(digits.charAt(i)));
            assertEquals(tf.getText().length(), tf.getCursorPosition(),
                    "caret after " + tf.getText());
        }
        assertEquals("(555) 123-4567", tf.getText());
    }

    @FormTest
    void typingAfterProgrammaticSetTextAppends() {
        TextField tf = new TextField();
        tf.setInputMask(new InputMask("(999) 999-9999"));
        tf.setText("555");
        assertEquals("(555", tf.getText());
        tf.setCursorPosition(tf.getText().length());
        tf.insertChars("1");
        assertEquals("(555) 1", tf.getText());
        assertEquals(7, tf.getCursorPosition());
        tf.insertChars("2");
        assertEquals("(555) 12", tf.getText());
        assertEquals(8, tf.getCursorPosition());
    }

    @Test
    void caretMapsPastInsertedLiterals() {
        InputMask m = new InputMask("(999) 999-9999");
        assertEquals(7, m.caretFor("(5551", 5, "(555) 1"));
        assertEquals(2, m.caretFor("(5x", 2, "(5"));
        assertEquals(0, m.caretFor("", 0, ""));
    }

    @Test
    void caretSkipsMaskLiteralDigitsWhenTypingOneByOne() {
        // "+1 (" holds a literal digit; it must not count as a typed character.
        InputMask m = new InputMask("+1 (999) 999-9999");
        String text = "";
        String typed = "5551234567";
        for (int i = 0; i < typed.length(); i++) {
            String raw = text + typed.charAt(i);
            String formatted = m.apply(raw);
            assertEquals(formatted.length(), m.caretFor(raw, raw.length(), formatted),
                    "after typing " + raw);
            text = formatted;
        }
        assertEquals("+1 (555) 123-4567", text);
    }

    @Test
    void caretIgnoresRejectedPastedCharacters() {
        InputMask m = new InputMask("+1 (999) 999-9999");
        String raw = "55x51";
        String formatted = m.apply(raw);
        assertEquals("+1 (555) 1", formatted);
        assertEquals(formatted.length(), m.caretFor(raw, raw.length(), formatted));
        // caret after the rejected x: two characters accepted before it
        assertEquals(6, m.caretFor(raw, 3, formatted));
    }

    @FormTest
    void removingTheMaskRestoresTheMaxSize() {
        TextField tf = new TextField();
        tf.setMaxSize(42);
        tf.setInputMask(new InputMask("99/99"));
        assertEquals(5, tf.getMaxSize());
        tf.setInputMask(new InputMask("999"));
        assertEquals(3, tf.getMaxSize());
        tf.setInputMask(null);
        assertEquals(42, tf.getMaxSize());
    }
}
