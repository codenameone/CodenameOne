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
package com.codenameone.office.edit;

import com.codename1.wordprocessing.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The reviewing pane names each kind of tracked change for what it did.
class DocReviewChangeKindTest {

    @Test
    void namesEveryKind() {
        assertEquals("Inserted", DocReview.changeKind(new Revision("1", Revision.INSERT, "a", null)));
        assertEquals("Deleted", DocReview.changeKind(new Revision("2", Revision.DELETE, "a", null)));
        assertEquals("Moved from", DocReview.changeKind(new Revision("3", Revision.MOVE_FROM, "a", null)));
        assertEquals("Moved to", DocReview.changeKind(new Revision("4", Revision.MOVE_TO, "a", null)));
        assertEquals("Formatted", DocReview.changeKind(new Revision("5", Revision.PROPERTY_CHANGE, "a", null)));
    }
}
