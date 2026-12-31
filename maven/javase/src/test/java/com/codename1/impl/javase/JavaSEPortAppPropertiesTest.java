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

    /// A long chain, one that comes back to itself, and one set to nothing.
    @Test
    public void variablesResolveAsTheBuildersResolveThem() {
        java.util.Map<String, String> set = new java.util.HashMap<String, String>();
        for (int i = 0; i < 20; i++) {
            set.put("var.v" + i, "${var.v" + (i + 1) + "}");
        }
        set.put("var.v20", "resolved");
        set.put("var.loop", "a${var.back}");
        set.put("var.back", "b${var.loop}");
        set.put("var.prefix", "");
        set.put("a.chain", "${var.v0}");
        set.put("a.twice", "${var.v19}${var.v19}");
        set.put("a.loop", "${var.loop}");
        set.put("a.empty", "${var.prefix:fallback}/v1");
        for (java.util.Map.Entry<String, String> e : set.entrySet()) {
            System.setProperty("codename1.arg." + e.getKey(), e.getValue());
        }
        try {
            String list = "a.chain,a.twice,a.loop,a.empty";
            assertEquals("resolved", JavaSEPort.appPropertyHint("a.chain", list));
            assertEquals("resolvedresolved", JavaSEPort.appPropertyHint("a.twice", list));
            assertEquals("ab${var.loop}", JavaSEPort.appPropertyHint("a.loop", list));
            assertEquals("/v1", JavaSEPort.appPropertyHint("a.empty", list));
        } finally {
            for (String k : set.keySet()) {
                System.clearProperty("codename1.arg." + k);
            }
        }
    }

    /// The list itself can be a variable, as the builders read it.
    @Test
    public void theListIsFilledInToo() {
        System.setProperty("codename1.arg.var.names", "a.first, orders.url");
        System.setProperty("codename1.arg.orders.url", "https://example.test");
        try {
            assertEquals("https://example.test", JavaSEPort.appPropertyHint("orders.url", "${var.names}"));
            assertNull(JavaSEPort.appPropertyHint("orders", "${var.names}"));
        } finally {
            System.clearProperty("codename1.arg.var.names");
            System.clearProperty("codename1.arg.orders.url");
        }
    }
}
