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
package com.codename1.extension;

import com.codename1.impl.ExtensionTransport;
import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/// A malformed message is logged and dropped. It runs under UITestBase because logging needs
/// an implementation; the other BrowserExtension tests run without a Display on purpose, so
/// that messages are handled on the calling thread.
class BrowserExtensionMalformedTest extends UITestBase {

    @AfterEach
    void reset() {
        ExtensionTransport.install(null);
        BrowserExtension.reset();
    }

    @Test
    void malformedMessagesAreIgnored() {
        ExtensionTransport.install(new ExtensionTransport() {
            @Override
            public String call(String op, String body) {
                return "probe".equals(op) ? "1.0" : null;
            }
        });
        BrowserExtension.reset();
        BrowserExtension.dispatchMessage("not json");
        BrowserExtension.dispatchMessage("[1, 2]");
        BrowserExtension.dispatchMessage("{\"type\":42}");
        BrowserExtension.dispatchMessage("{\"type\":\"guide.complete\"}");
        BrowserExtension.dispatchMessage(null);
        flushSerialCalls();
    }
}
