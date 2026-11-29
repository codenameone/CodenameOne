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

/// The answers a command run for an agent gets: no dialog opens, and what a dialog would
/// have said is collected for the agent to read.
///
/// The agent's one value answers the questions in order. A choice takes the text up to the
/// first `=` and matches it to a label, ignoring case; whatever follows the `=` answers the
/// next question for a value. So `Title...=Q1 sales` picks a menu's "Title..." and then names
/// the title. A question for a value with no choice before it takes the whole value, `=` and
/// all, so a formula passes through untouched.
public final class ScriptedAnswers implements Ask.Answers {
    private String remaining;
    private final StringBuilder said = new StringBuilder(); //NOPMD AvoidStringBufferField - lives for one command

    /// An answerer for one command.
    ///
    /// #### Parameters
    ///
    /// - `value`: the agent's value, or null for none
    public ScriptedAnswers(String value) {
        this.remaining = value;
    }

    @Override
    public String value(String title) {
        if (remaining == null) {
            note(title + ": not answered; give it after the choice, as \"Choice=answer\"");
            return null;
        }
        String v = remaining;
        remaining = null;
        return v;
    }

    @Override
    public int choice(String title, String[] labels) {
        String head = remaining;
        String rest = null;
        if (head != null) {
            int eq = head.indexOf('=');
            if (eq >= 0) {
                rest = head.substring(eq + 1);
                head = head.substring(0, eq);
            }
            for (int i = 0; i < labels.length; i++) {
                if (head.trim().equalsIgnoreCase(labels[i])) {
                    remaining = rest;
                    return i;
                }
            }
        }
        StringBuilder b = new StringBuilder(title).append(": pass one of these as the value:");
        for (String l : labels) {
            b.append(" \"").append(l).append('"');
        }
        note(b.toString());
        return -1;
    }

    @Override
    public void told(String title, String text) {
        note(text);
    }

    private void note(String text) {
        if (said.length() > 0) {
            said.append('\n');
        }
        said.append(text);
    }

    /// What the command's dialogs would have shown, one per line.
    ///
    /// #### Returns
    ///
    /// the text, empty when nothing was shown
    public String getSaid() {
        return said.toString();
    }
}
