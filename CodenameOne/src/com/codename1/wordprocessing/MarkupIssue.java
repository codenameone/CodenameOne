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
package com.codename1.wordprocessing;

/// Something in a document that a markup format cannot hold, found by `MarkupProfile.check`.
public final class MarkupIssue {
    private final String blockId;
    private final int start;
    private final int end;
    private final MarkupProfile.Feature feature;
    private final String message;

    MarkupIssue(String blockId, int start, int end, MarkupProfile.Feature feature, String message) {
        this.blockId = blockId;
        this.start = start;
        this.end = end;
        this.feature = feature;
        this.message = message;
    }

    /// The block the issue is in: a top-level block, or a paragraph inside a table cell.
    ///
    /// #### Returns
    ///
    /// the block id, or null for something of the whole document (headers and footers)
    public String getBlockId() {
        return blockId;
    }

    /// The first character the issue covers, when it is about characters of a paragraph.
    ///
    /// #### Returns
    ///
    /// the offset in the paragraph's text, or -1 when the issue is about the whole block
    public int getStart() {
        return start;
    }

    /// The end of the characters the issue covers, exclusive.
    ///
    /// #### Returns
    ///
    /// the offset in the paragraph's text, or -1 when the issue is about the whole block
    public int getEnd() {
        return end;
    }

    /// What would be lost.
    ///
    /// #### Returns
    ///
    /// the feature
    public MarkupProfile.Feature getFeature() {
        return feature;
    }

    /// A sentence for the user, such as "Underline is not supported in Markdown".
    ///
    /// #### Returns
    ///
    /// the message
    public String getMessage() {
        return message;
    }

    /// The block, range, feature and message.
    ///
    /// #### Returns
    ///
    /// a description for logs
    @Override
    public String toString() {
        return blockId + "[" + start + "," + end + ") " + feature + ": " + message;
    }
}
