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
package com.codenameone.office.server;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.collab.CollabDocument;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The owner's write-back of an end-to-end encrypted session: it writes when the
/// session moved, never twice for the same state, and a failed write is tried again.
@CodenameOneTest
public class SnapshotWriteBackTest {
    @Test
    public void writesOnlyWhatChangedAndRetriesAFailure() {
        final int[] writes = new int[1];
        final boolean[] fail = new boolean[1];
        SnapshotWriteBack w = new SnapshotWriteBack(() -> {
            if (fail[0]) {
                throw new IOException("offline");
            }
            writes[0]++;
        });
        CollabDocument doc = new CollabDocument("owner");
        assertFalse(w.writeIfChanged(null));
        w.markWritten(doc);
        assertFalse(w.writeIfChanged(doc), "nothing new since it opened");
        doc.getText("t").insert(0, "a");
        fail[0] = true;
        assertFalse(w.writeIfChanged(doc));
        fail[0] = false;
        assertTrue(w.writeIfChanged(doc), "a failed write is tried again");
        assertFalse(w.writeIfChanged(doc));
        doc.getText("t").insert(1, "b");
        assertTrue(w.writeIfChanged(doc));
        assertEquals(2, writes[0]);
    }
}
