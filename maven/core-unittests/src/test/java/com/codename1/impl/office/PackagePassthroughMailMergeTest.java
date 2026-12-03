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

import java.io.UnsupportedEncodingException;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A mail merge setup naming an external data source is carried with that relationship.
class PackagePassthroughMailMergeTest {
    private static final String RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/"
            + "package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://x/mailMergeSource\""
            + " Target=\"file:///C:/data.xls\" TargetMode=\"External\"/>"
            + "<Relationship Id=\"rId3\" Type=\"http://x/recipientData\" Target=\"recipientData.xml\"/>"
            + "</Relationships>";

    @Test
    void anExternalSourceIsRenamedAndCarried() throws UnsupportedEncodingException {
        StringBuilder rels = new StringBuilder();
        String e = PackagePassthrough.mailMergeRelationships("<w:mailMerge><w:dataSource r:id=\"rId1\"/>"
                + "</w:mailMerge>", RELS.getBytes("UTF-8"), rels);
        assertTrue(e.startsWith("<w:mailMerge xmlns:r="), e);
        assertTrue(e.indexOf("rId1") < 0, e);
        int at = e.indexOf("r:id=\"") + 6;
        String id = e.substring(at, e.indexOf('"', at));
        String r = rels.toString();
        assertTrue(r.indexOf("Id=\"" + id + "\"") >= 0, r);
        assertTrue(r.indexOf("Target=\"file:///C:/data.xls\" TargetMode=\"External\"") >= 0, r);
        assertTrue(r.indexOf("<Relationship ") == r.lastIndexOf("<Relationship "), r);
    }

    @Test
    void aSourceInsideThePackageIsNotCarried() throws UnsupportedEncodingException {
        assertNull(PackagePassthrough.mailMergeRelationships("<w:mailMerge><w:recipientData r:id=\"rId3\"/>"
                + "</w:mailMerge>", RELS.getBytes("UTF-8"), new StringBuilder()));
    }

    @Test
    void theRecipientDataPartIsCarriedUnderANewName() throws UnsupportedEncodingException {
        java.util.Map<String, byte[]> src = new java.util.HashMap<String, byte[]>();
        src.put("word/_rels/settings.xml.rels", RELS.getBytes("UTF-8"));
        src.put("word/recipientData.xml", "<w:recipients/>".getBytes("UTF-8"));
        StringBuilder rels = new StringBuilder();
        java.util.Map<String, String> parts = new java.util.HashMap<String, String>();
        String e = PackagePassthrough.mailMergeRelationships("<w:mailMerge><w:dataSource r:id=\"rId1\"/>"
                + "<w:odso><w:recipientData r:id=\"rId3\"/></w:odso></w:mailMerge>", src,
                "word/settings.xml", rels, parts);
        assertTrue(e != null && e.indexOf("rId3") < 0 && e.indexOf("rId1") < 0, e);
        assertTrue(parts.size() == 1, parts.toString());
        String name = parts.keySet().iterator().next();
        assertTrue(name.startsWith("word/") && !"word/recipientData.xml".equals(name), name);
        assertTrue("word/recipientData.xml".equals(parts.get(name)), parts.toString());
        String r = rels.toString();
        assertTrue(r.indexOf("Target=\"" + name.substring(5) + "\"/>") >= 0, r);
        assertTrue(r.indexOf("TargetMode=\"External\"") >= 0, r);
    }
}
