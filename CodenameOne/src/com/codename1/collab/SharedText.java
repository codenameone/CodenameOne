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
package com.codename1.collab;

import java.util.ArrayList;
import java.util.List;

/// Plain text that several people type into at once.
///
/// Each character is an element of the sequence, so two people typing at the
/// same spot keep both their words, in the same order on every replica, and a
/// deletion never removes text the deleting replica had not seen.
@com.codename1.impl.SharedWithBackend
public final class SharedText extends SharedSequence {
    SharedText(CollabDocument document, String name) {
        super(document, name);
    }

    @Override
    String kind() {
        return "text";
    }

    /// Inserts text.
    ///
    /// #### Parameters
    ///
    /// - `index`: the character index to insert at, 0 to `length()`
    ///
    /// - `text`: the text to insert
    public void insert(int index, String text) {
        if (text == null || text.length() == 0) {
            return;
        }
        List<String> chars = new ArrayList<String>(text.length());
        for (int i = 0; i < text.length(); i++) {
            chars.add(String.valueOf(text.charAt(i)));
        }
        insertValues(index, chars);
    }

    /// Replaces a range with other text, as one undoable step.
    ///
    /// #### Parameters
    ///
    /// - `index`: the first character to replace
    ///
    /// - `count`: how many characters to replace
    ///
    /// - `text`: the replacement
    public void replace(int index, int count, String text) {
        CollabDocument doc = getDocument();
        doc.beginGroupInternal();
        try {
            // cn1-rule: RemovesThenRefuses - remove refuses a bad range before it changes anything, and text fits
            // wherever that range began
            remove(index, count);
            insert(index, text);
        } finally {
            doc.endGroupInternal();
        }
    }

    /// An element that is not exactly one character came from a list that lost
    /// this name to the text. Showing it would make `length()` and the indices
    /// disagree with `toString()`, so it is kept hidden; the decision depends
    /// only on the value, so every replica hides the same elements.
    @Override
    boolean hides(String value) {
        return value == null || value.length() != 1;
    }

    /// The number of characters.
    ///
    /// #### Returns
    ///
    /// the length
    public int length() {
        return size();
    }

    /// The current text.
    ///
    /// #### Returns
    ///
    /// the text
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(size());
        for (Rga.Node n = rga.first(); n != null; n = n.next) {
            if (n.shown()) {
                sb.append(n.value);
            }
        }
        return sb.toString();
    }
}
