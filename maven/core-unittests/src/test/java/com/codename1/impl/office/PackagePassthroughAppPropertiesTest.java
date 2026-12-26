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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The application properties a save carries: what is still true, in the transitional
/// namespace, never the stale statistics.
class PackagePassthroughAppPropertiesTest {
    @Test
    void strictAppPropertiesKeepTheSettingAndDropTheStatistics() {
        String strict = "<?xml version=\"1.0\"?><Properties xmlns=\"http://purl.oclc.org/ooxml/officeDocument/"
                + "extendedProperties\"><Template>Normal.dotm</Template><Pages>3</Pages><Words>28</Words>"
                + "<Company>A &amp; B</Company><Manager/><TotalTime>13</TotalTime>"
                + "<TitlesOfParts><vt:vector size=\"1\"><vt:lpstr>x</vt:lpstr></vt:vector></TitlesOfParts>"
                + "<AppVersion>16.0000</AppVersion></Properties>";
        String out = new String(PackagePassthrough.appProperties(strict.getBytes(StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8);
        assertTrue(out.indexOf("officeDocument/2006/extended-properties") > 0, out);
        assertTrue(out.indexOf("<Template>Normal.dotm</Template>") > 0, out);
        assertTrue(out.indexOf("<Company>A &amp; B</Company>") > 0, out);
        assertFalse(out.indexOf("Pages") >= 0 || out.indexOf("Words") >= 0 || out.indexOf("TotalTime") >= 0, out);
        assertFalse(out.indexOf("TitlesOfParts") >= 0 || out.indexOf("AppVersion") >= 0
                || out.indexOf("Manager") >= 0, out);
    }
}
