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
package com.codename1.push;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Display;
import org.junit.jupiter.api.Assertions;

public class PushContentTest extends UITestBase {

    @FormTest
    public void testPushContent() {
        // PushContent relies on Display properties "com.codename1.push.prop.*"
        Display d = Display.getInstance();
        d.setProperty("com.codename1.push.prop.title", "Test Title");
        d.setProperty("com.codename1.push.prop.body", "Test Body");
        d.setProperty("com.codename1.push.prop.type", "1");

        Assertions.assertTrue(PushContent.exists());

        PushContent content = PushContent.get();
        Assertions.assertNotNull(content);
        Assertions.assertEquals("Test Title", content.getTitle());
        Assertions.assertEquals("Test Body", content.getBody());
        Assertions.assertEquals(1, content.getType());

        // After get(), it should be cleared
        Assertions.assertFalse(PushContent.exists());
    }

    @FormTest
    public void openedIsReportedOnceAndOnlyWhenSet() {
        PushContent.reset();
        PushContent.setBody("arrived");
        Assertions.assertFalse(PushContent.get().isOpened());

        // A managed push the user tapped carries nothing else
        PushContent.setOpened(true);
        Assertions.assertTrue(PushContent.exists());
        Assertions.assertTrue(PushContent.get().isOpened());
        Assertions.assertFalse(PushContent.exists());

        PushContent.setOpened(true);
        PushContent.setOpened(false);
        Assertions.assertFalse(PushContent.exists());
    }
}
