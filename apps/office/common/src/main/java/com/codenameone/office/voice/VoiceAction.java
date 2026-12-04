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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// What a spoken phrase asks for: commands from the suite's registry to run in order,
/// text to type, or nothing the grammar knows, which goes to the assistant.
public final class VoiceAction {
    /// The phrase named one or more commands.
    public static final int COMMANDS = 0;
    /// The phrase is text to type where the caret is.
    public static final int DICTATION = 1;
    /// The grammar does not know the phrase.
    public static final int UNMATCHED = 2;

    private final int kind;
    private final String text;
    private final List<String[]> steps = new ArrayList<String[]>();

    private VoiceAction(int kind, String text) {
        this.kind = kind;
        this.text = text;
    }

    static VoiceAction command(String id, String arg) {
        return new VoiceAction(COMMANDS, null).then(id, arg);
    }

    static VoiceAction dictation(String text) {
        return new VoiceAction(DICTATION, text);
    }

    static VoiceAction unmatched(String text) {
        return new VoiceAction(UNMATCHED, text);
    }

    VoiceAction then(String id, String arg) {
        steps.add(new String[] {id, arg});
        return this;
    }

    /// One of [#COMMANDS], [#DICTATION] or [#UNMATCHED].
    ///
    /// #### Returns
    ///
    /// the kind
    public int getKind() {
        return kind;
    }

    /// The text to type, or the phrase as heard when nothing matched.
    ///
    /// #### Returns
    ///
    /// the text, or null for commands
    public String getText() {
        return text;
    }

    /// The commands to run, each a command id and its argument (null for none).
    ///
    /// #### Returns
    ///
    /// the steps, in order
    public List<String[]> getSteps() {
        return Collections.unmodifiableList(steps);
    }

    @Override
    public String toString() {
        if (kind != COMMANDS) {
            return (kind == DICTATION ? "type:" : "unmatched:") + text;
        }
        StringBuilder b = new StringBuilder();
        for (String[] s : steps) {
            if (b.length() > 0) {
                b.append(" then ");
            }
            b.append(s[0]);
            if (s[1] != null) {
                b.append('(').append(s[1]).append(')');
            }
        }
        return b.toString();
    }
}
