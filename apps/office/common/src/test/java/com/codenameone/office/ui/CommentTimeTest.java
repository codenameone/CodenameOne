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
package com.codenameone.office.ui;

import org.junit.jupiter.api.Test;

import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A comment made at 14:30 in a UTC+2 zone showed 12:30: comments are stamped in UTC, as the
/// file formats want, and the pane printed the stamp's digits. It shows the reader's time.
public class CommentTimeTest {
    @Test
    public void aCommentShowsTheReadersTime() {
        TimeZone was = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jerusalem"));
        try {
            assertEquals("2026-12-25 14:30", CommentsPane.time("2026-12-25T12:30:00Z"));
            // past midnight there is the next day
            assertEquals("2026-12-26 01:15", CommentsPane.time("2026-12-25T23:15:00Z"));
            // an offset is honoured as written
            assertEquals("2026-12-25 14:30", CommentsPane.time("2026-12-25T07:30:00-05:00"));
            // a stamp with no zone is a local time already
            assertEquals("2026-12-25 12:30", CommentsPane.time("2026-12-25T12:30:00"));
            // and anything else as written
            assertEquals("yesterday", CommentsPane.time("yesterday"));
        } finally {
            TimeZone.setDefault(was);
        }
    }
}
