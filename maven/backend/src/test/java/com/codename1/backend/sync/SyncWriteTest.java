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
package com.codename1.backend.sync;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the application's rules are told about an edit.
class SyncWriteTest {
    private static final List<String> NONE = Collections.<String>emptyList();

    private static SyncWrite write(Object before, Object after, String... changed) {
        return new SyncWrite("ann", before, after, Arrays.asList(changed), NONE, NONE, NONE);
    }

    @Test
    void anEditOfAllowedFieldsChangesOnlyThem() {
        SyncWrite edit = write("before", "after", "status", "note");
        assertTrue(edit.changesOnly("note", "status", "photo"));
        assertFalse(edit.changesOnly("status"));
    }

    /// A delete changes no field, and must not pass for an edit of allowed ones.
    @Test
    void aDeleteIsNeverAnEditOfAllowedFields() {
        SyncWrite delete = write("before", null);
        assertTrue(delete.isDelete());
        assertFalse(delete.changesOnly("status"));
        assertFalse(delete.changesOnly());
    }
}
