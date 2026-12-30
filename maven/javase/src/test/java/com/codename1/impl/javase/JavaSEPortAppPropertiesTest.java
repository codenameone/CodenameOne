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
package com.codename1.impl.javase;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// The simulator answers for the build hints a project lists in `appProperties`, as the stub a
/// builder writes does on a device, and for no other: a hint that is not listed may be a password.
public class JavaSEPortAppPropertiesTest {
    @Test
    public void onlyAListedHintIsAnswered() {
        System.setProperty("codename1.arg.orders.url", "https://staging.example.com");
        System.setProperty("codename1.arg.orders.password", "hunter2");
        try {
            String list = "google.clientId, orders.url";
            assertEquals("https://staging.example.com", JavaSEPort.appPropertyHint("orders.url", list));
            assertNull(JavaSEPort.appPropertyHint("orders.password", list));
            assertNull(JavaSEPort.appPropertyHint("orders", list));
            assertNull(JavaSEPort.appPropertyHint("orders.url", null));
        } finally {
            System.clearProperty("codename1.arg.orders.url");
            System.clearProperty("codename1.arg.orders.password");
        }
    }

    /// Trimmed, blank as unset and with its variables filled in, as a builder writes it.
    @Test
    public void aValueReadsAsItDoesOnADevice() {
        String[] set = {"a.url", "  ${var.base}/v1 ", "a.blank", "   ", "a.other", "${var.none:x}${var.gone}",
                "var.base", "https://${var.host}", "var.host", "h.example"};
        for (int i = 0; i < set.length; i += 2) {
            System.setProperty("codename1.arg." + set[i], set[i + 1]);
        }
        try {
            String list = "a.url,a.blank,a.other";
            assertEquals("https://h.example/v1", JavaSEPort.appPropertyHint("a.url", list));
            assertNull(JavaSEPort.appPropertyHint("a.blank", list));
            assertEquals("x${var.gone}", JavaSEPort.appPropertyHint("a.other", list));
        } finally {
            for (int i = 0; i < set.length; i += 2) {
                System.clearProperty("codename1.arg." + set[i]);
            }
        }
    }
}
