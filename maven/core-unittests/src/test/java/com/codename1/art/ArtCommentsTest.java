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
package com.codename1.art;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Art comments through the native format, SVG metadata and copy().
class ArtCommentsTest extends UITestBase {
    private static ArtDocument doc() {
        ArtDocument d = new ArtDocument(100, 50);
        List<ArtComment> c = new ArrayList<ArtComment>();
        c.add(new ArtComment("c1", null, "Ann", "2026-01-02T03:04:05Z", "Too \"wide\"\nreally & <so>", "n1", 12.5, 7, true));
        c.add(new ArtComment("c2", "c1", "Bob", "2026-01-03T00:00:00Z", "Agreed", null, 12.5, 7, true));
        d.setComments(c);
        return d;
    }

    private static void check(ArtDocument back) {
        List<ArtComment> c = back.getComments();
        assertEquals(2, c.size());
        assertEquals("c1", c.get(0).id);
        assertNull(c.get(0).parentId);
        assertEquals("Ann", c.get(0).author);
        assertEquals("2026-01-02T03:04:05Z", c.get(0).date);
        assertEquals("Too \"wide\"\nreally & <so>", c.get(0).text);
        assertEquals("n1", c.get(0).nodeId);
        assertEquals(12.5, c.get(0).x, 1e-9);
        assertEquals(7, c.get(0).y, 1e-9);
        assertTrue(c.get(0).resolved);
        assertEquals("c1", c.get(1).parentId);
        assertEquals("Bob", c.get(1).author);
        assertNull(c.get(1).nodeId);
    }

    @Test
    void survivesNativeFormat() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NativeFormat.write(doc(), out);
        check(NativeFormat.read(new ByteArrayInputStream(out.toByteArray())));
    }

    @Test
    void survivesSvgMetadata() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SvgWriter.write(doc(), out);
        check(ArtFormats.read(out.toByteArray()));
    }

    @Test
    void survivesCopy() {
        check(doc().copy());
    }
}
