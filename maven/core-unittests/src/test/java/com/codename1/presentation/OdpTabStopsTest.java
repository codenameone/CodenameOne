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
package com.codename1.presentation;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// The tab stops of a slide paragraph's style are read into the model and written back.
class OdpTabStopsTest {
    private static final String TABS = "<style:tab-stops><style:tab-stop style:position=\"2in\""
            + " style:type=\"right\" style:leader-style=\"dotted\" style:leader-text=\".\"/>"
            + "</style:tab-stops>";

    @Test
    void paragraphTabStopsSurviveARoundTrip() throws IOException {
        byte[] plain = Decks.everything().toBytes(Presentation.Format.ODP);
        Map<String, byte[]> parts = unzip(plain);
        String content = new String(parts.get("content.xml"), StandardCharsets.UTF_8);
        String withTabs = addTabs(content);
        assertTrue(withTabs.indexOf("<style:tab-stop ") > 0, "the deck has paragraph styles");
        parts.put("content.xml", withTabs.getBytes(StandardCharsets.UTF_8));
        Presentation deck = Presentation.read(new ByteArrayInputStream(zip(parts)),
                Presentation.Format.ODP);
        String saved = new String(unzip(deck.toBytes(Presentation.Format.ODP)).get("content.xml"),
                StandardCharsets.UTF_8);
        assertTrue(saved.indexOf("<style:tab-stop style:position=\"144pt\" style:type=\"right\""
                + " style:leader-style=\"dotted\" style:leader-text=\".\"/>") > 0, saved);
    }

    private static String addTabs(String content) {
        StringBuilder b = new StringBuilder();
        int at = 0;
        String mark = "style:family=\"paragraph\"><style:paragraph-properties";
        for (int i = content.indexOf(mark); i >= 0; i = content.indexOf(mark, at)) {
            int end = content.indexOf("/>", i);
            b.append(content, at, end).append('>').append(TABS).append("</style:paragraph-properties>");
            at = end + 2;
        }
        return b.append(content.substring(at)).toString();
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                o.write(buf, 0, n);
            }
            m.put(e.getName(), o.toByteArray());
        }
        return m;
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }
}
