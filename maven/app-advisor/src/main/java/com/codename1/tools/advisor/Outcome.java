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

/// What a check found, worst first.
public enum Outcome {
    /// The store refuses the build, or the feature does nothing.
    BLOCKER,
    /// Often refused, or a risk somebody has to decide on.
    WARNING,
    /// Worth knowing before the upload.
    NOTE,
    /// The advisor could not look, and says why. Never counted as passed.
    NOT_CHECKED,
    /// Looked, and found nothing wrong.
    PASS,
    /// The application does nothing the check is about.
    NOT_APPLICABLE;

    /// Whether somebody has to act on it.
    public boolean isFinding() {
        return compareTo(NOTE) <= 0;
    }

    /// Whether it is `limit` or worse.
    public boolean atLeast(Outcome limit) {
        return compareTo(limit) <= 0;
    }
}
