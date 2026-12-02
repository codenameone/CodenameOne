/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The timing tree of a source slide goes back onto the written slide while its shapes keep
/// their ids, and stays the writer's when a shape is gone or the builds were edited.
class PackagePassthroughAnimationsTest {

    private static final String TREE = "<anim:par presentation:node-type=\"timing-root\">"
            + "<anim:seq presentation:node-type=\"main-sequence\"><anim:par smil:begin=\"id1.begin\">"
            + "<anim:par presentation:node-type=\"on-click\"><anim:animateMotion smil:targetElement=\"s1\""
            + " svg:path=\"m0 0l1 1\"/></anim:par></anim:par></anim:seq></anim:par>";

    private static String content(String page) {
        return "<office:document-content><office:body><office:presentation>" + page
                + "</office:presentation></office:body></office:document-content>";
    }

    private static String srcPage() {
        return "<draw:page draw:name=\"p1\" xml:id=\"id1\" draw:id=\"id1\"><draw:frame draw:id=\"s1\"/>"
                + TREE + "</draw:page>";
    }

    @Test
    void treeComesBackWhileShapesKeepTheirIds() {
        String written = "<anim:par presentation:node-type=\"timing-root\"><anim:par"
                + " presentation:node-type=\"on-click\"><anim:set smil:targetElement=\"s1\"/></anim:par></anim:par>";
        String out = content("<draw:page draw:name=\"p1\"><draw:frame draw:id=\"s1\"/>" + written
                + "</draw:page>");
        String r = PackagePassthrough.odpAnimations(content(srcPage()), out);
        assertTrue(r.indexOf("anim:animateMotion") > 0, r);
        assertTrue(r.indexOf("<anim:set") < 0, r);
        assertTrue(r.indexOf("<draw:page draw:name=\"p1\" xml:id=\"id1\" draw:id=\"id1\">") >= 0, r);
    }

    @Test
    void writerTreeStaysWhenTheShapeIsGone() {
        String out = content("<draw:page draw:name=\"p1\"><draw:frame draw:id=\"s2\"/></draw:page>");
        assertEquals(out, PackagePassthrough.odpAnimations(content(srcPage()), out));
    }

    @Test
    void writerTreeStaysWhenTheBuildsWereEdited() {
        String out = content("<draw:page draw:name=\"p1\"><draw:frame draw:id=\"s1\"/></draw:page>");
        assertEquals(out, PackagePassthrough.odpAnimations(content(srcPage()), out));
    }

    @Test
    void nestedTimingTreeIsFoundWhole() {
        int[] t = PackagePassthrough.timingRoot(srcPage());
        assertEquals(TREE, srcPage().substring(t[0], t[1]));
    }
}
