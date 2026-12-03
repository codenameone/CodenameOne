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

/// Text document markup the model does not hold that the carry puts back: change regions a
/// carried mark still names, and the user field declarations of a header.
class PackagePassthroughOdtCarryTest {

    private static final String REGION = "<text:changed-region text:id=\"ct1\"><text:insertion>"
            + "<office:change-info><dc:creator>A</dc:creator><dc:date>2020-03-10T21:12:25</dc:date>"
            + "</office:change-info></text:insertion></text:changed-region>";

    @Test
    void regionNamedByCarriedMarkComesBack() {
        String src = "<office:body><office:text><text:tracked-changes>" + REGION
                + "</text:tracked-changes><text:change-start text:change-id=\"ct1\"/>"
                + "<text:p>x</text:p></office:text></office:body>";
        String out = "<office:body><office:text><text:change-start text:change-id=\"ct1\"/>"
                + "<text:p>x</text:p></office:text></office:body>";
        assertEquals(src, PackagePassthrough.textChangeRegions(src, out));
    }

    @Test
    void regionNoMarkNamesStaysOut() {
        String src = "<office:text><text:tracked-changes>" + REGION + "</text:tracked-changes>"
                + "<text:p>x</text:p></office:text>";
        String out = "<office:text><text:change text:change-id=\"zz\"/><text:p>x</text:p></office:text>";
        assertEquals(out, PackagePassthrough.textChangeRegions(src, out));
    }

    @Test
    void headerFieldDeclsComeBack() {
        String decls = "<text:user-field-decls><text:user-field-decl office:value-type=\"string\""
                + " office:string-value=\"v\" text:name=\"F\"/></text:user-field-decls>";
        String src = "<office:master-styles><style:master-page style:name=\"Standard\">"
                + "<style:header>" + decls + "<text:p><text:user-field-get text:name=\"F\">v"
                + "</text:user-field-get></text:p></style:header></style:master-page>"
                + "</office:master-styles>";
        String out = "<office:master-styles><style:master-page style:name=\"Standard\" "
                + "style:page-layout-name=\"pm1\"><style:header><text:p>v</text:p></style:header>"
                + "</style:master-page></office:master-styles>";
        String r = PackagePassthrough.headerFieldDecls(src, out);
        assertTrue(r.indexOf("<style:header>" + decls + "<text:p>v") >= 0, r);
        assertEquals(r, PackagePassthrough.headerFieldDecls(src, r));
    }
}
