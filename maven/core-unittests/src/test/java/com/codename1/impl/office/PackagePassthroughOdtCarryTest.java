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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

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

    private static byte[] zip(String... nameAndText) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(bo);
        for (int i = 0; i < nameAndText.length; i += 2) {
            z.putNextEntry(new ZipEntry(nameAndText[i]));
            z.write(nameAndText[i + 1].getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        return bo.toByteArray();
    }

    private static Set<String> names(byte[] pkg) throws Exception {
        Set<String> r = new HashSet<String>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(pkg));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            r.add(e.getName());
        }
        return r;
    }

    private static final String MANIFEST_HEAD = "<manifest:manifest xmlns:manifest=\"urn:oasis:names:"
            + "tc:opendocument:xmlns:manifest:1.0\">";

    @Test
    void fallbackPictureTheMarkupNamesIsCarriedBesideTheWrittenModel() throws Exception {
        String content = "<office:document-content><office:body><office:text><text:p><draw:frame>"
                + "<draw:plugin xlink:href=\"Models/duck/duck.json\"/><draw:image xlink:href=\""
                + "Models/Fallbacks/duck.png\"/></draw:frame></text:p></office:text></office:body>"
                + "</office:document-content>";
        byte[] src = zip("META-INF/manifest.xml", MANIFEST_HEAD + "<manifest:file-entry manifest:"
                + "full-path=\"Models/Fallbacks/duck.png\" manifest:media-type=\"\"/></manifest:manifest>",
                "content.xml", content, "Models/duck/duck.json", "{}", "Models/Fallbacks/duck.png", "png",
                "Models/Fallbacks/unused.png", "png");
        byte[] out = zip("META-INF/manifest.xml", MANIFEST_HEAD + "</manifest:manifest>",
                "content.xml", content, "Models/duck/duck.json", "{}");
        Set<String> r = names(PackagePassthrough.carry(src, out));
        assertTrue(r.contains("Models/Fallbacks/duck.png"), r.toString());
        assertTrue(!r.contains("Models/Fallbacks/unused.png"), r.toString());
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
