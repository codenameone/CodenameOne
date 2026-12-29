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
package com.codename1.tools.advisor;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/// One thing the advisor checks. The ID never changes: `store-audit-accepted.txt` files name it.
public final class Rule {
    private final String id;
    private final String area;
    private final String title;
    private final List<Target> targets;
    private final String policy;

    Rule(String id, String area, String title, String policy, Target... targets) {
        this.id = id;
        this.area = area;
        this.title = title;
        this.policy = policy;
        this.targets = Arrays.asList(targets);
    }

    /// The stable ID, `IAP-NO-RESTORE`.
    public String id() {
        return id;
    }

    /// The group the rule is shown in, `Payments`.
    public String area() {
        return area;
    }

    /// What is checked, as a statement that is true when it passes.
    public String title() {
        return title;
    }

    /// The platforms it is about.
    public List<Target> targets() {
        return Collections.unmodifiableList(targets);
    }

    /// The policy it comes from, a guideline number or a URL; empty when it is Codename One's own.
    public String policy() {
        return policy;
    }
}
