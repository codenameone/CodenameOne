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

import com.codename1.presentation.Presentation;
import com.codename1.presentation.Slide;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Package-root parts of a presentation that no slide names: an encryption agent's wrapped
/// document and its seal, and a chart nothing reaches.
class PptxPackageRootPartsTest {
    private static final String DDP = "http://schemas.dell.com/ddp/2016/relationships/";

    private static Map<String, byte[]> deck() throws IOException {
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("One"));
        return unzip(new Presentation().withSlides(slides).toBytes(Presentation.Format.PPTX));
    }

    private static byte[] save(byte[] src) throws IOException {
        Presentation deck = Presentation.read(new ByteArrayInputStream(src), Presentation.Format.PPTX);
        return PackagePassthrough.carry(src, deck.toBytes(Presentation.Format.PPTX));
    }

    @Test
    void anEncryptedDocumentAndItsMetadataRideAlongButNotTheStaleSeal() throws IOException {
        Map<String, byte[]> p = deck();
        byte[] xen = new byte[] {1, 2, 3, 4, 5, (byte) 0xF0};
        p.put("ddp/ddpfile.xen", xen);
        p.put("docProps/metadata.xml", utf("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<items version=\"1\">"
                + "<item><key>watermark</key><value>false</value></item></items>"));
        p.put("docProps/hmac.xml", utf("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<hmacs version=\"2\" key=\"k\">"
                + "<hmac file=\"content\" type=\"sha256\">AAAA</hmac></hmacs>"));
        String ct = str(p.get("[Content_Types].xml"));
        p.put("[Content_Types].xml", utf(ct.replace("<Default ",
                "<Default Extension=\"xen\" ContentType=\"application/octet-stream\"/><Default ")));
        String rels = str(p.get("_rels/.rels"));
        p.put("_rels/.rels", utf(rels.replace("</Relationships>",
                "<Relationship Id=\"rDellMetadataFile\" Type=\"" + DDP + "metadataFile\" Target=\"docProps/metadata.xml\"/>"
                + "<Relationship Id=\"rDellEncryptedDoc\" Type=\"" + DDP + "xenFile\" Target=\"ddp/ddpfile.xen\"/>"
                + "<Relationship Id=\"rDellHmacFile\" Type=\"" + DDP + "hmacFile\" Target=\"docProps/hmac.xml\"/>"
                + "</Relationships>")));
        byte[] src = zip(p);
        byte[] saved = save(src);
        Map<String, byte[]> out = unzip(saved);
        String outRels = str(out.get("_rels/.rels"));
        assertTrue(outRels.indexOf(DDP + "xenFile") > 0, outRels);
        assertTrue(outRels.indexOf(DDP + "metadataFile") > 0, outRels);
        assertFalse(outRels.indexOf(DDP + "hmacFile") > 0, outRels);
        byte[] carriedXen = null;
        byte[] carriedMeta = null;
        for (Map.Entry<String, byte[]> e : out.entrySet()) {
            if (e.getKey().endsWith(".xen")) {
                carriedXen = e.getValue();
            } else if (str(e.getValue()).indexOf("<items version=\"1\">") >= 0) {
                carriedMeta = e.getValue();
            }
        }
        assertNotNull(carriedXen);
        assertArrayEquals(xen, carriedXen);
        assertNotNull(carriedMeta);
        List<String> lost = PackagePassthrough.losses(src, saved);
        assertTrue(lost.toString().indexOf("hmac") < 0 && lost.toString().indexOf("octet-stream") < 0
                && lost.toString().indexOf("items") < 0, lost.toString());
    }

    @Test
    void aChartNothingReachesIsNoLoss() throws IOException {
        Map<String, byte[]> p = deck();
        p.put("ppt/charts/chart1.xml", utf("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\">"
                + "<c:chart><c:plotArea><c:layout/></c:plotArea></c:chart></c:chartSpace>"));
        String ct = str(p.get("[Content_Types].xml"));
        p.put("[Content_Types].xml", utf(ct.replace("</Types>", "<Override PartName=\"/ppt/charts/chart1.xml\" "
                + "ContentType=\"application/vnd.openxmlformats-officedocument.drawingml.chart+xml\"/></Types>")));
        byte[] src = zip(p);
        List<String> lost = PackagePassthrough.losses(src, save(src));
        assertFalse(lost.contains("charts"), lost.toString());
    }

    private static byte[] utf(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String str(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            m.put(e.getName(), read(z));
        }
        return m;
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            o.write(buf, 0, n);
        }
        return o.toByteArray();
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
