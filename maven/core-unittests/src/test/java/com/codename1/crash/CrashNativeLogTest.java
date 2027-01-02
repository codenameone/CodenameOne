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
package com.codename1.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The platform log in a crash report goes through the scrubber, as the message and the stack do. */
class CrashNativeLogTest extends UITestBase {

    @AfterEach
    void noLog() {
        implementation.setNativeLogSnapshot(null);
        CrashProtection.setScrubber(new PiiScrubber());
    }

    @Test
    void theLogIsScrubbed() {
        implementation.setNativeLogSnapshot("I/App: signed in johndoe@example.com\nI/App: order 12345678, line 42\n");
        String log = CrashProtection.build(new RuntimeException("x")).nativeLog;
        assertEquals("I/App: signed in joh***@example.com\nI/App: order [num], line 42\n", log);
    }

    @Test
    void anAddressAtTheCutIsScrubbedBeforeTheLogIsTrimmed() {
        StringBuilder b = new StringBuilder();
        while (b.length() < CrashReportPayload.MAX_NATIVE_LOG_LEN - 9) {
            b.append('-');
        }
        implementation.setNativeLogSnapshot(b.append(" johndoe@example.com").toString());
        String json = CrashProtection.build(new RuntimeException("x")).toJson();
        assertFalse(json.contains("johndoe"), "half an address is still a name");
    }

    @Test
    void theScrubberOfTheApplicationSeesTheLog() {
        implementation.setNativeLogSnapshot("token=abc");
        CrashProtection.setScrubber(new PiiScrubber() {
            @Override
            public String scrubMessage(String message) {
                return message == null ? null : "gone";
            }
        });
        assertEquals("gone", CrashProtection.build(new RuntimeException("x")).nativeLog);
    }

    @Test
    void aPortWithoutALogStillReports() {
        CrashReportPayload p = CrashProtection.build(new RuntimeException("x"));
        assertNull(p.nativeLog);
        assertTrue(p.toJson().contains("RuntimeException"));
    }
}
