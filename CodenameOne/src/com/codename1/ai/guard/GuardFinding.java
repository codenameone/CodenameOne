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

/// One thing a [GuardRule] noticed.
@com.codename1.impl.SharedWithBackend
public final class GuardFinding {
    private final String rule;
    private final String detail;
    private final double score;

    /// A finding.
    ///
    /// #### Parameters
    ///
    /// - `rule`: the rule's name
    ///
    /// - `detail`: what was seen, for a log; never the whole input
    ///
    /// - `score`: how suspicious, where 1.0 alone is enough to block
    public GuardFinding(String rule, String detail, double score) {
        this.rule = rule;
        this.detail = detail;
        this.score = score;
    }

    /// The rule's name.
    public String getRule() {
        return rule;
    }

    /// What was seen.
    public String getDetail() {
        return detail;
    }

    /// How suspicious it is.
    public double getScore() {
        return score;
    }

    @Override
    public String toString() {
        return rule + "(" + score + "): " + detail;
    }
}
