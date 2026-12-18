/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.ai.guard;

import java.util.ArrayList;
import java.util.List;

/// The text a [GuardRule] is inspecting, and where it reports.
@com.codename1.impl.SharedWithBackend
public final class GuardInput {
    private String text;
    private final GuardSource source;
    private final List<GuardFinding> findings = new ArrayList<GuardFinding>();
    private boolean changed;
    private boolean blocked;

    GuardInput(String text, GuardSource source) {
        this.text = text == null ? "" : text;
        this.source = source;
    }

    /// The text as the previous rules left it.
    public String getText() {
        return text;
    }

    /// Where it came from.
    public GuardSource getSource() {
        return source;
    }

    /// Replaces the text with a cleaned version.
    public void replace(String cleaned, String rule, String detail) {
        if (cleaned != null && !cleaned.equals(text)) {
            text = cleaned;
            changed = true;
            findings.add(new GuardFinding(rule, detail, 0));
        }
    }

    /// Records a suspicion; scores add up across rules.
    public void flag(String rule, String detail, double score) {
        findings.add(new GuardFinding(rule, detail, score));
    }

    /// Blocks the input outright, whatever the scores.
    public void block(String rule, String detail) {
        blocked = true;
        findings.add(new GuardFinding(rule, detail, 1.0));
    }

    List<GuardFinding> findings() {
        return findings;
    }

    boolean isChanged() {
        return changed;
    }

    boolean isBlocked() {
        return blocked;
    }
}
