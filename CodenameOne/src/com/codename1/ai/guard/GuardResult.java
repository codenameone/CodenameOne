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

import java.util.Collections;
import java.util.List;

/// The outcome of [PromptGuard#check(String, GuardSource)].
@com.codename1.impl.SharedWithBackend
public final class GuardResult {
    private final GuardVerdict verdict;
    private final String text;
    private final List<GuardFinding> findings;
    private final double score;

    GuardResult(GuardVerdict verdict, String text, List<GuardFinding> findings, double score) {
        this.verdict = verdict;
        this.text = text;
        this.findings = Collections.unmodifiableList(findings);
        this.score = score;
    }

    /// The decision.
    public GuardVerdict getVerdict() {
        return verdict;
    }

    /// True unless the verdict is [GuardVerdict#BLOCK].
    public boolean isAllowed() {
        return verdict != GuardVerdict.BLOCK;
    }

    /// The text to use: cleaned when the verdict is [GuardVerdict#SANITIZE].
    public String getText() {
        return text;
    }

    /// Everything the rules reported, for a log or an audit trail.
    public List<GuardFinding> getFindings() {
        return findings;
    }

    /// The summed suspicion score.
    public double getScore() {
        return score;
    }

    /// A one-line summary for a log.
    public String describe() {
        StringBuilder b = new StringBuilder(verdict.name());
        for (GuardFinding f : findings) {
            b.append("; ").append(f);
        }
        return b.toString();
    }
}
