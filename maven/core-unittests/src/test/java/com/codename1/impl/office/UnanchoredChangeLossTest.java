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

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A changed region no mark in the text names is not counted as lost.
class UnanchoredChangeLossTest {
    private static final String LOG_HEAD = "<office:text><text:tracked-changes>";

    private static String region(String id) {
        return "<text:changed-region text:id=\"" + id + "\"><text:deletion><text:p>x"
                + "<text:change text:change-id=\"" + id + "\"/></text:p></text:deletion>"
                + "</text:changed-region>";
    }

    private static String strip(String xml) throws Exception {
        return new String(PackagePassthrough.withoutUnanchoredChanges(xml.getBytes("UTF-8")), "UTF-8");
    }

    @Test
    void regionNamedOnlyFromItselfIsLeftOut() throws Exception {
        String xml = LOG_HEAD + region("a") + region("b") + "</text:tracked-changes>"
                + "<text:p>y<text:change text:change-id=\"b\"/></text:p></office:text>";
        assertEquals(LOG_HEAD + region("b") + "</text:tracked-changes>"
                + "<text:p>y<text:change text:change-id=\"b\"/></text:p></office:text>", strip(xml));
    }

    @Test
    void anchoredRegionsStay() throws Exception {
        String xml = LOG_HEAD + region("a") + "</text:tracked-changes>"
                + "<text:p><text:change-start text:change-id=\"a\"/>y</text:p></office:text>";
        assertEquals(xml, strip(xml));
    }
}
