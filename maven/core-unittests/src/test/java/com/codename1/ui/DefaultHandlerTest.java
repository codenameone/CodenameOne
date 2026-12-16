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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;

import static org.junit.jupiter.api.Assertions.assertFalse;

/// A platform without a default-handler API answers "unsupported", "not the default" and
/// "request not made", and asking never throws.
class DefaultHandlerTest extends UITestBase {

    @FormTest
    void unsupportedPlatformAnswersNo() {
        Display d = Display.getInstance();
        assertFalse(d.isDefaultHandlerSupported());
        assertFalse(CN.isDefaultHandlerSupported());
        assertFalse(d.isDefaultHandler("public.plain-text"));
        assertFalse(CN.isDefaultHandler("org.openxmlformats.wordprocessingml.document"));
        assertFalse(d.setDefaultHandler(new String[] {"public.plain-text"}));
        assertFalse(CN.setDefaultHandler(new String[] {"public.html"}));
        assertFalse(d.isDefaultHandler(null));
        assertFalse(d.setDefaultHandler(null));
        assertFalse(d.setDefaultHandler(new String[0]));
    }
}
