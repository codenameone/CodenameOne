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

/// One build hint in effect.
public final class HintRow {
    private final String name;
    private final String value;
    private final String source;
    private final String where;
    private final String doc;
    private final String platform;
    private final Outcome outcome;
    private final String message;

    HintRow(String name, Hints.Origin origin, String value, String doc, String platform, Outcome outcome,
            String message) {
        this.name = name;
        this.value = value;
        this.source = origin.kind();
        this.where = origin.where();
        this.doc = doc;
        this.platform = platform;
        this.outcome = outcome;
        this.message = message;
    }

    /// The hint, without `codename1.arg.`.
    public String name() {
        return name;
    }

    /// The value a build reads. A secret is masked.
    public String value() {
        return value;
    }

    /// `settings`, `annotation` or `library`.
    public String source() {
        return source;
    }

    /// Where it is set.
    public String where() {
        return where;
    }

    /// What it does, from the catalog; empty when the catalog has no text.
    public String doc() {
        return doc;
    }

    /// The platform it is read for.
    public String platform() {
        return platform;
    }

    /// The worst thing known about it.
    public Outcome outcome() {
        return outcome;
    }

    /// What is wrong with it; empty when nothing is.
    public String message() {
        return message;
    }
}
