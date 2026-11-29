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
package com.codenameone.office.commands;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// How an agent's one value answers a command's dialogs.
public class ScriptedAnswersTest {
    private static final String[] MENU = {"Title...", "Bigger", "Remove chart"};

    @Test
    public void aChoiceThenAValueSplitAtTheFirstEquals() {
        ScriptedAnswers a = new ScriptedAnswers("title...=Sales = cost");
        assertEquals(0, a.choice("Chart", MENU));
        assertEquals("Sales = cost", a.value("Chart title"), "everything after the first '=' is the answer");
        assertEquals("", a.getSaid());
    }

    @Test
    public void aValueWithNoChoiceTakesTheWholeValue() {
        ScriptedAnswers a = new ScriptedAnswers("=SUM(A1:A3)");
        assertEquals("=SUM(A1:A3)", a.value("Formula"), "a formula passes through untouched");
    }

    @Test
    public void anUnmatchedChoiceListsTheLabels() {
        ScriptedAnswers a = new ScriptedAnswers("Smaller");
        assertEquals(-1, a.choice("Chart", MENU));
        assertTrue(a.getSaid().contains("\"Bigger\""), a.getSaid());
        assertTrue(a.getSaid().contains("\"Remove chart\""), a.getSaid());
    }

    @Test
    public void aQuestionLeftWithoutAnAnswerSaysHowToGiveOne() {
        ScriptedAnswers a = new ScriptedAnswers("Title...");
        assertEquals(0, a.choice("Chart", MENU));
        assertNull(a.value("Chart title"), "cancelled rather than answered with the menu entry");
        assertTrue(a.getSaid().contains("Choice=answer"), a.getSaid());
    }

    @Test
    public void messagesAreCollected() {
        ScriptedAnswers a = new ScriptedAnswers(null);
        a.told("Chart", "There is nothing to chart here");
        a.told("Chart", "Second");
        assertEquals("There is nothing to chart here\nSecond", a.getSaid());
    }

    @Test
    public void thePreviousAnswererComesBackAfterAFailure() {
        Ask.Answers before = new ScriptedAnswers("x");
        Ask.setAnswers(before);
        try {
            Ask.Answers saved = Ask.getAnswers();
            Ask.setAnswers(new ScriptedAnswers(null));
            try {
                throw new IllegalStateException("command failed");
            } catch (IllegalStateException expected) {
                // the try/finally EditorTools uses
            } finally {
                Ask.setAnswers(saved);
            }
            assertEquals(before, Ask.getAnswers());
        } finally {
            Ask.setAnswers(null);
        }
    }
}
