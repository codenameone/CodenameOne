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
package com.codename1.ui.util;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Hashtable;
import com.codename1.ui.Display;
import static com.codename1.testing.TestUtils.*;

public class ResourcesCoverageTest extends UITestBase {

    @FormTest
    public void testMediaRule() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);

        dos.writeShort(1);
        dos.writeByte(0xF2);
        dos.writeUTF("myTheme");

        dos.writeShort(2);

        dos.writeUTF("@dummyKey");
        dos.writeUTF("dummyValue");

        String platform = Display.getInstance().getPlatformName();
        // Suffix "Color" is important so Resources knows to read an int.
        dos.writeUTF("platform-" + platform + "-myKeyColor");
        dos.writeInt(0x00FF00);

        dos.close();

        Resources res = Resources.open(new ByteArrayInputStream(baos.toByteArray()), 160);
        Hashtable theme = res.getTheme("myTheme");

        assertTrue(theme.containsKey("myKeyColor"));
    }

    // a theme sizing the default font, read where native font names are not supported
    // (the headless CSS compiler merging an earlier theme) dereferenced the null font
    @FormTest
    public void testDefaultFontSizeWithoutNativeFonts() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(1);
        dos.writeByte(0xF2);
        dos.writeUTF("sized");
        dos.writeShort(3);
        dos.writeUTF("@defaultFontSizeInt");
        dos.writeUTF("14");
        dos.writeUTF("@defaultTabletFontSizeInt");
        dos.writeUTF("16");
        dos.writeUTF("@defaultDesktopFontSizeInt");
        dos.writeUTF("13");
        dos.close();

        com.codename1.ui.Font before = com.codename1.ui.Font.getDefaultFont();
        implementation.setNativeFontSchemeSupported(false);
        try {
            Resources res = Resources.open(new ByteArrayInputStream(baos.toByteArray()), 160);
            assertTrue("14".equals(res.getTheme("sized").get("@defaultFontSizeInt")), "the constant is read");
            assertSame(before, com.codename1.ui.Font.getDefaultFont(), "the default font is kept");
        } finally {
            implementation.setNativeFontSchemeSupported(true);
        }
    }
}
