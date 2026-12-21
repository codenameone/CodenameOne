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
package com.codename1.builders;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// Project XML must never pull in a file through an external entity (issue #6507).
class SecureXmlTest {
    @TempDir
    Path tmp;

    private String secretUri() throws Exception {
        File secret = tmp.resolve("secret.txt").toFile();
        Files.write(secret.toPath(), "TOPSECRET".getBytes(StandardCharsets.UTF_8));
        return secret.toURI().toString();
    }

    private static ByteArrayInputStream in(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void doctypeIsRejected() throws Exception {
        String xml = "<!DOCTYPE root [<!ENTITY xxe SYSTEM \"" + secretUri() + "\">]>"
                + "<root><import>&xxe;</import></root>";
        assertThrows(Exception.class, () -> SecureXml.newDocumentBuilder().parse(in(xml)));
    }

    @Test
    void plainXmlStillParses() throws Exception {
        Document d = SecureXml.newDocumentBuilder().parse(in("<resources><color name=\"a\">#fff</color></resources>"));
        assertEquals("#fff", d.getElementsByTagName("color").item(0).getTextContent());
    }

    @Test
    void plistDoctypeParsesWithoutLoadingAnything() throws Exception {
        // the DTD URL is unreachable, so loading it would fail the parse
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" "
                + "\"http://127.0.0.1:1/PropertyList-1.0.dtd\"><plist><dict><key>K</key><string>V</string></dict></plist>";
        Document d = SecureXml.newPlistDocumentBuilder().parse(in(xml));
        assertEquals("V", d.getElementsByTagName("string").item(0).getTextContent());
    }

    @Test
    void plistInternalEntityKeepsItsText() throws Exception {
        String xml = "<!DOCTYPE plist [<!ENTITY bundle \"com.example.app\">]>"
                + "<plist><string>&bundle;</string></plist>";
        Document d = SecureXml.newPlistDocumentBuilder().parse(in(xml));
        assertEquals("com.example.app", d.getDocumentElement().getTextContent());
    }

    @Test
    void plistExternalEntityIsNotExpanded() throws Exception {
        String xml = "<!DOCTYPE plist [<!ENTITY xxe SYSTEM \"" + secretUri() + "\">]>"
                + "<plist><string>&xxe;</string></plist>";
        Document d = SecureXml.newPlistDocumentBuilder().parse(in(xml));
        assertFalse(d.getDocumentElement().getTextContent().contains("TOPSECRET"));
    }
}
