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
package com.codename1.ai.edit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// What an agent turn or a script run did.
public final class EditResult {
    private final String text;
    private final List<String> applied;
    private final List<String> errors;

    EditResult(String text, List<String> applied, List<String> errors) {
        this.text = text == null ? "" : text;
        this.applied = Collections.unmodifiableList(new ArrayList<String>(applied));
        this.errors = Collections.unmodifiableList(new ArrayList<String>(errors));
    }

    /// The model's closing words, empty for a script.
    public String getText() {
        return text;
    }

    /// Every operation that ran, as script lines.
    public List<String> getApplied() {
        return applied;
    }

    /// Every operation that failed, with the reason.
    public List<String> getErrors() {
        return errors;
    }

    /// True when at least one operation changed the document.
    public boolean isChanged() {
        return !applied.isEmpty();
    }
}
