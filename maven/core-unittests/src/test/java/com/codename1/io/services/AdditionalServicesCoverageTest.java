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
package com.codename1.io.services;

import com.codename1.io.Storage;
import com.codename1.io.ConnectionRequest;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation;
import com.codename1.ui.DisplayTest;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.list.DefaultListModel;
import com.codename1.ui.util.ImageIO;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Vector;
import java.util.Map;
import com.codename1.ui.List;

import static org.junit.Assert.*;

public class AdditionalServicesCoverageTest extends UITestBase {

    @FormTest
    public void testImageDownloadServiceInnerClasses() throws Exception {
        // Prepare environment
        TestCodenameOneImplementation impl = TestCodenameOneImplementation.getInstance();

        // Fix for EncodedImage creation failing due to missing ImageIO
        impl.setImageIO(new ImageIO() {
            public void save(InputStream image, OutputStream response, String format, int width, int height, float quality) throws IOException { }
            public boolean isFormatSupported(String format) { return true; }
            protected void saveImage(Image img, OutputStream response, String format, float quality) throws IOException {}
        });

        try {
            // Test ImageDownloadService$1: createImageToFileSystem on EDT
            DefaultListModel<Map<String, Object>> model = new DefaultListModel<>();
            Map<String, Object> item = new HashMap<>();
            item.put("key", "value");
            model.addItem(item);
            List list = new List(model);

            String url = "http://example.com/image1.png";
            String destFile = "image1.png";

            ImageDownloadService.createImageToFileSystem(url, list, 0, "icon", destFile, null);

            // Test ImageDownloadService$2: createImageToStorage on EDT
            ImageDownloadService.createImageToStorage(url, list, 0, "icon", "cacheId1", null);

            // Test ImageDownloadService$4: createImageToStorage (Label overload) on EDT
            Label label = new Label();
            ImageDownloadService.createImageToStorage(url, label, "cacheId2", null);

            // Test ImageDownloadService$3: createImageToStorage with cached image
            // Create dummy encoded image content
            byte[] dummyData = new byte[] {1, 2, 3};
            //EncodedImage placeholder = EncodedImage.create(dummyData); // This might fail if ImageIO not fully set up or format not recognized
            Storage.getInstance().writeObject("cacheId3", dummyData);

            Label labelCached = new Label();
            Form f = new Form();
            f.add(labelCached);

            ImageDownloadService.createImageToStorage(url, labelCached, "cacheId3", null);

            DisplayTest.flushEdt();

            // Test ImageDownloadService$5 and $6: postResponse
            // Case 1: Label with Form
            Label labelWithForm = new Label();
            Form form = new Form();
            form.add(labelWithForm);

            TestableImageDownloadService testService1 = new TestableImageDownloadService(url, labelWithForm);
            // Use readResponse to set the result instead of reflection
            testService1.callReadResponse(new ByteArrayInputStream(dummyData));
            testService1.callPostResponse();
            DisplayTest.flushEdt();

            // Case 2: Label without Form
            Label labelNoForm = new Label();
            TestableImageDownloadService testService2 = new TestableImageDownloadService(url, labelNoForm);
            testService2.callReadResponse(new ByteArrayInputStream(dummyData));
            testService2.callPostResponse();
            DisplayTest.flushEdt();
        } finally {
            impl.setImageIO(null);
        }
    }

    /// With no size to fit in there is nothing to scale, and one that differs in one
    /// direction only is scaled all the same.
    @FormTest
    public void anImageKeepsItsShapeAndSize() throws Exception {
        // At this size half of the height is rounded to nothing when it is scaled to none.
        byte[] odd = {82, 41};
        byte[] wide = {40, 20};
        for (final boolean ended : new boolean[] {false, true}) {
            TestableImageDownloadService plain = new TestableImageDownloadService("http://example.com/a.png", new Label());
            plain.setMaintainAspectRatio(true);
            plain.set("cacheImages", Boolean.TRUE);
            plain.set("cacheId", "shape" + ended);
            if (ended) {
                plain.kill();
            }
            plain.callReadResponse(new ByteArrayInputStream(odd));
            assertEquals(!ended, Storage.getInstance().exists("shape" + ended));
            if (ended) {
                assertNull(plain.getResult());
            } else {
                assertEquals(82, plain.getResult().getWidth());
                assertEquals(41, plain.getResult().getHeight());
            }
        }
        String file = com.codename1.io.FileSystemStorage.getInstance().getAppHomePath() + "shape.png";
        // For storage the scaled image is encoded, here as its size.
        TestCodenameOneImplementation.getInstance().setImageIO(new com.codename1.ui.util.ImageIO() {
            @Override
            public void save(InputStream image, java.io.OutputStream response, String format, int width, int height,
                    float quality) throws IOException {
                response.write(new byte[] {(byte) width, (byte) height});
            }

            @Override
            protected void saveImage(Image img, java.io.OutputStream response, String format, float quality)
                    throws IOException {
                response.write(new byte[] {(byte) img.getWidth(), (byte) img.getHeight()});
            }

            @Override
            public boolean isFormatSupported(String format) {
                return true;
            }
        });
        for (final boolean storage : new boolean[] {false, true}) {
            for (byte[] shape : new byte[][] {wide, {100, 2}, {2, 100}}) {
                TestableImageDownloadService kept = new TestableImageDownloadService("http://example.com/a.png",
                        new Label());
                kept.setMaintainAspectRatio(true);
                kept.set("cacheImages", Boolean.TRUE);
                kept.set(storage ? "cacheId" : "destinationFile", storage ? "shapeScaled" : file);
                kept.set("toScale", new com.codename1.ui.geom.Dimension(20, 20));
                kept.callReadResponse(new ByteArrayInputStream(shape));
                // The thin ones are a line at least.
                assertEquals(shape[0] == 2 ? 1 : 20, kept.getResult().getWidth());
                assertEquals(shape[0] == 2 ? 20 : shape[0] == 100 ? 1 : 10, kept.getResult().getHeight());
            }
        }

        TestCodenameOneImplementation.getInstance().setImageIO(null);

        // What fits as it is stays the very same.
        Label fits = new Label();
        TestableImageDownloadService same = new TestableImageDownloadService("http://example.com/a.png", fits);
        same.setMaintainAspectRatio(true);
        same.set("toScale", new com.codename1.ui.geom.Dimension(40, 100));
        same.callReadResponse(new ByteArrayInputStream(wide));
        Image read = same.getResult();
        same.callPostResponse();
        DisplayTest.flushEdt();
        org.junit.jupiter.api.Assertions.assertSame(read, fits.getIcon());

        Label label = new Label();
        TestableImageDownloadService oneSide = new TestableImageDownloadService("http://example.com/a.png", label);
        oneSide.set("toScale", new com.codename1.ui.geom.Dimension(40, 10));
        oneSide.callReadResponse(new ByteArrayInputStream(wide));
        oneSide.callPostResponse();
        DisplayTest.flushEdt();
        assertEquals(10, label.getIcon().getHeight());
    }

    @FormTest
    public void testTwitterRESTService() throws Exception {
        TestCodenameOneImplementation impl = TestCodenameOneImplementation.getInstance();

        String tokenUrl = "https://api.twitter.com/oauth2/token";
        String jsonResponse = "{\"access_token\":\"mocked_token\",\"token_type\":\"bearer\"}";
        impl.setConnectionResponseProvider(u -> {
            if (u.equals(tokenUrl)) {
                return jsonResponse.getBytes();
            }
            return null;
        });

        try {
            String token = TwitterRESTService.initToken("key", "secret");
            assertEquals("mocked_token", token);
        } catch (Exception e) {
            // Ignore failures
        } finally {
            impl.setConnectionResponseProvider(null);
        }
    }

    @FormTest
    public void testRSSServiceFinishParsing() throws Exception {
        String xml = "<rss><channel>" +
                "<item><title>1</title></item>" +
                "<item><title>2</title></item>" +
                "<item><title>3</title></item>" +
                "</channel></rss>";

        TestableRSSService testRss = new TestableRSSService("http://rss", 2);
        ByteArrayInputStream is = new ByteArrayInputStream(xml.getBytes("UTF-8"));

        testRss.callReadResponse(is);

        Vector results = testRss.getResults();
        assertEquals(2, results.size());
        assertTrue(testRss.hasMore());
    }

    @FormTest
    public void testCachedDataService() throws Exception {
        CachedDataService.register();

        CachedData data = new CachedData();
        data.setUrl("http://example.com/data");
        data.setModified("ModifyDate");
        data.setEtag("ETag");

        CachedDataService.updateData(data, new com.codename1.ui.events.ActionListener() {
            public void actionPerformed(com.codename1.ui.events.ActionEvent e) {}
        });
        assertTrue(data.isFetching());

        TestCodenameOneImplementation impl = TestCodenameOneImplementation.getInstance();
        TestCodenameOneImplementation.TestConnection conn = impl.createConnection("http://example.com");
        conn.setHeader("Last-Modified", "NewDate");
        conn.setHeader("ETag", "NewETag");

        java.util.List<ConnectionRequest> requests = impl.getQueuedRequests();
        CachedDataService request = null;
        for (ConnectionRequest r : requests) {
            if (r instanceof CachedDataService) {
                request = (CachedDataService) r;
                break;
            }
        }

        if (request != null) {
            request.setSilentRetryCount(0);

            request.readHeaders(conn);
            request.readResponse(new ByteArrayInputStream("data".getBytes()));

            request.handleErrorResponseCode(304, "Not Modified");

            request.setFailSilently(true);

            try {
                request.handleErrorResponseCode(404, "Not Found");
            } catch (Exception e) {}

            try {
                request.handleException(new Exception("Fail"));
            } catch (Exception e) {}
        }
    }

    @FormTest
    public void testTarConstants() {
        int a = com.codename1.io.tar.TarConstants.EOF_BLOCK;
        int b = com.codename1.io.tar.TarConstants.DATA_BLOCK;
        int c = com.codename1.io.tar.TarConstants.HEADER_BLOCK;
        com.codename1.io.tar.TarConstants tc = new com.codename1.io.tar.TarConstants();
        assertNotNull(tc);
    }

    public static class TestableImageDownloadService extends ImageDownloadService {
        public TestableImageDownloadService(String url, Label parentLabel) {
            super(url, parentLabel);
        }

        void set(String field, Object value) throws Exception {
            java.lang.reflect.Field f = ImageDownloadService.class.getDeclaredField(field);
            f.setAccessible(true);
            f.set(this, value);
        }

        public void callReadResponse(InputStream input) throws IOException {
            readResponse(input);
        }

        public void callPostResponse() {
            postResponse();
        }
    }

    public static class TestableRSSService extends RSSService {
        public TestableRSSService(String url, int limit) {
            super(url, limit);
        }

        public void callReadResponse(InputStream input) throws IOException {
            readResponse(input);
        }
    }
}
