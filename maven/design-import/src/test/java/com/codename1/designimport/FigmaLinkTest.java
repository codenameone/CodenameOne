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

package com.codename1.designimport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FigmaLinkTest {
    @Test
    void linksGiveTheirFileKeyAndName() {
        String l = "https://www.figma.com/design/AbC123xyz/Mobile-Kit?node-id=0-1&t=x";
        assertEquals("AbC123xyz", DesignImportService.figmaKey(l));
        assertEquals("Mobile Kit", DesignImportService.figmaName(l, "AbC123xyz"));
        assertEquals("K9", DesignImportService.figmaKey("https://figma.com/file/K9/Old"));
        assertEquals("K9", DesignImportService.figmaKey("https://www.figma.com/proto/K9"));
        assertEquals("Figma K9", DesignImportService.figmaName("https://www.figma.com/proto/K9", "K9"));
        assertTrue(ImportWizard.isDesign(l));
    }

    @Test
    void otherPathsAreNotLinks() {
        assertNull(DesignImportService.figmaKey("/Users/me/figma.com/design/x.sketch"));
        assertNull(DesignImportService.figmaKey("https://www.figma.com/community/file/123"));
        assertNull(DesignImportService.figmaKey(null));
    }

    @Test
    void aLinkWithNoTokenSaysWhereToGetOne() {
        if (System.getenv("FIGMA_TOKEN") != null) {
            return;
        }
        java.util.Map<String, Object> a = new java.util.LinkedHashMap<String, Object>();
        a.put("path", "https://www.figma.com/design/AbC/Kit");
        Object err = new DesignImportService().call("open", a).get("error");
        assertTrue(String.valueOf(err).contains("Personal access tokens"), String.valueOf(err));
    }

    /// What "Save local copy" writes in Figma: a ZIP, and in older versions what is in it alone.
    @Test
    void aLocalCopySaysToUseTheLink() throws Exception {
        java.io.ByteArrayOutputStream zip = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(zip)) {
            for (String name : new String[] {"canvas.fig", "thumbnail.png", "meta.json"}) {
                out.putNextEntry(new java.util.zip.ZipEntry(name));
                out.write("fig-kiwi".getBytes("UTF-8"));
                out.closeEntry();
            }
        }
        for (byte[] file : new byte[][] {zip.toByteArray(), "fig-kiwi\u0001\u0002".getBytes("UTF-8")}) {
            java.util.Map<String, Object> a = new java.util.LinkedHashMap<String, Object>();
            a.put("base64", com.codename1.util.Base64.encodeNoNewline(file));
            a.put("name", "week.fig");
            String err = String.valueOf(new DesignImportService().call("open", a).get("error"));
            assertTrue(err.contains("Copy link") && err.contains("FIGMA_TOKEN"), err);
        }
        assertFalse(DesignImportService.isFigmaCopy("{}".getBytes("UTF-8")));
        assertFalse(DesignImportService.isFigmaCopy(new byte[0]));
    }

    @Test
    void aKeyIsAsciiOnly() {
        assertEquals("Ab", DesignImportService.figmaKey("https://www.figma.com/design/Ab\u00e9cd/Kit"));
    }

    @Test
    void classAndPackageNamesMustBeJava() {
        assertTrue(ImportSession.javaName("LoginForm", false));
        assertTrue(ImportSession.javaName("com.acme.app", true));
        assertFalse(ImportSession.javaName("../../tmp/x", false));
        assertFalse(ImportSession.javaName("Login Form", false));
        assertFalse(ImportSession.javaName("com.My-App", true));
        assertFalse(ImportSession.javaName("com..acme", true));
        assertFalse(ImportSession.javaName("com.class", true));
        assertFalse(ImportSession.javaName("a.b", false));
        assertFalse(ImportSession.javaName("", true));
        assertEquals("C: users P gina", JavaEmitter.comment("C:\\users\nP\u00e1gina"));
        java.util.Map<String, Object> o = new java.util.LinkedHashMap<String, Object>();
        o.put("className", "../evil");
        try {
            new ImportSession(null, "x").applyOptions(o);
            org.junit.jupiter.api.Assertions.fail("accepted a path as a class name");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("../evil"));
        }
    }
}
