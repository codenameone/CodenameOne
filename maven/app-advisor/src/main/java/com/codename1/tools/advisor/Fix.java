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

/// A change to one build hint that settles a finding.
public final class Fix {
    private final String hint;
    private final String value;
    private final boolean text;

    private Fix(String hint, String value, boolean text) {
        this.hint = hint;
        this.value = value;
        this.text = text;
    }

    /// Set the hint to a value.
    static Fix set(String hint, String value) {
        return new Fix(hint, value, false);
    }

    /// Set the hint to a sentence only the developer can write; `example` shows the kind.
    static Fix write(String hint, String example) {
        return new Fix(hint, example, true);
    }

    /// Remove the hint.
    static Fix remove(String hint) {
        return new Fix(hint, null, false);
    }

    /// The hint, without `codename1.arg.`.
    public String hint() {
        return hint;
    }

    /// The new value, an example of it when [#needsText], or null: to remove the hint, or with [#needsText] because
    /// there is no example.
    public String value() {
        return value;
    }

    /// Whether the developer has to supply the value.
    public boolean needsText() {
        return text;
    }
}
