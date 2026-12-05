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
package com.codenameone.office.workflow;

import com.codenameone.office.api.SubmissionDto;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the Submissions screen says of a record the server sent.
public class SubmissionsScreenTest {
    @Test
    public void aLineNamesWhoWhatWhereAndHowItWent() {
        String line = ApprovalsUi.describe(new SubmissionDto("1", "2026-12-01T10:00:00Z", "alice", "Essay box",
                "g", "Class 7", "d", "essay.docx", 120, "0123456789abcdef", "v3", "mailed", ""));
        assertTrue(line.startsWith("essay.docx by alice (Class 7) to Essay box"), line);
        assertTrue(line.contains("delivered (mailed)") && line.contains("version v3"), line);
        assertTrue(line.contains("SHA-256 0123456789ab") && !line.contains("cdef"), line);
        String hidden = ApprovalsUi.describe(new SubmissionDto("2", "t", "bob", "Box", "", "", "d", "", 1,
                "x", "", "failed", "Restricted"));
        assertTrue(hidden.startsWith("A Restricted document by bob to Box"), hidden);
        assertTrue(hidden.contains("delivery failed"), hidden);
        assertFalse(hidden.contains("version"), hidden);
    }
}
