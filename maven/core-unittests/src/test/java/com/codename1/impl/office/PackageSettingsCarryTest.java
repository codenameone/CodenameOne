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

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The settings a Word save carries from the source, and the stray parts its loss report
/// leaves out.
class PackageSettingsCarryTest {
    private static byte[] b(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void splitCompatIsJoined() {
        String src = "<w:settings><w:compat><w:doNotExpandShiftReturn/></w:compat><w:compat>"
                + "<w:compatSetting w:name=\"compatibilityMode\" w:val=\"12\"/></w:compat></w:settings>";
        String first = "<w:compat><w:doNotExpandShiftReturn/></w:compat>";
        assertEquals("<w:compat><w:doNotExpandShiftReturn/><w:compatSetting w:name=\"compatibilityMode\""
                + " w:val=\"12\"/></w:compat>", PackagePassthrough.allCompat(src, first));
        String one = "<w:settings>" + first + "</w:settings>";
        assertEquals(first, PackagePassthrough.allCompat(one, first));
    }

    @Test
    void hyphenationOffComesBackButOnNeverDoes() {
        String out = "<w:settings><w:defaultTabStop w:val=\"720\"/><w:characterSpacingControl"
                + " w:val=\"doNotCompress\"/></w:settings>";
        String off = PackagePassthrough.offHyphenation(
                "<w:settings><w:autoHyphenation w:val=\"false\"/></w:settings>", out);
        assertTrue(off.indexOf("<w:autoHyphenation w:val=\"false\"/><w:characterSpacingControl") > 0, off);
        // an "on" the writer left out was switched off by an edit
        assertEquals(out, PackagePassthrough.offHyphenation(
                "<w:settings><w:autoHyphenation/></w:settings>", out));
    }

    @Test
    void onlyPartsARelationshipNamesAreTargeted() {
        Map<String, byte[]> p = new HashMap<String, byte[]>();
        p.put("_rels/.rels", b("<Relationships><Relationship Id=\"r1\" Target=\"word/document.xml\"/>"
                + "</Relationships>"));
        p.put("word/_rels/document.xml.rels", b("<Relationships><Relationship Id=\"r1\""
                + " Target=\"media/My%20Pic.PNG\"/><Relationship Id=\"r2\" Target=\"http://x\""
                + " TargetMode=\"External\"/></Relationships>"));
        Set<String> t = PackagePassthrough.targeted(p);
        assertTrue(t.contains("word/document.xml"), t.toString());
        assertTrue(t.contains(PackagePassthrough.foldPart("word/media/my pic.png")), t.toString());
        assertFalse(t.contains("7973.xml"), t.toString());
        assertEquals(2, t.size(), t.toString());
    }
}
