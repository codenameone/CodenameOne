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
package com.codenameone.office;

import org.junit.jupiter.api.Test;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The version the About box shows is the one stamped into the installed bundle.
public class OfficeVersionTest {
    @Test
    public void theAboutBoxAndTheBundleAgree() throws Exception {
        Properties p = new Properties();
        try (InputStream in = new FileInputStream("codenameone_settings.properties")) {
            p.load(in);
        }
        assertEquals(OfficeVersion.VERSION, p.getProperty("codename1.version"));
        assertEquals(String.valueOf(OfficeVersion.BUILD), p.getProperty("codename1.arg.ios.bundleVersion"));
        assertEquals(String.valueOf(OfficeVersion.BUILD), p.getProperty("codename1.arg.android.versionCode"));
    }
}
