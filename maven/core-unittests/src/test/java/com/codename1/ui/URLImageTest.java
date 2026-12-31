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
package com.codename1.ui;

import com.codename1.io.NetworkManager;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation;
import org.junit.jupiter.api.Assertions;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class URLImageTest extends UITestBase {

    private EncodedImage createPlaceholder() {
        byte[] data = new byte[]{1, 1, (byte) 0xff};
        return EncodedImage.create(data, 1, 1, true);
    }

    @FormTest
    void testCreateToStorageReusesInstance() {
        EncodedImage placeholder = createPlaceholder();
        URLImage first = URLImage.createToStorage(placeholder, "storageKey-1", "http://example.com/a");
        URLImage second = URLImage.createToStorage(placeholder, "storageKey-1", "http://example.com/a");
        URLImage third = URLImage.createToStorage(placeholder, "storageKey-2", "http://example.com/b");

        assertSame(first, second);
        assertNotSame(first, third);
    }

    @FormTest
    void testExceptionHandlerSetter() {
        AtomicBoolean invoked = new AtomicBoolean();
        URLImage.ErrorCallback callback = (image, error) -> invoked.set(true);
        URLImage.setExceptionHandler(callback);
        assertSame(callback, URLImage.getExceptionHandler());
        URLImage.getExceptionHandler().onError(null, new Exception());
        assertTrue(invoked.get());
    }

    @FormTest
    public void testDownloadCompleted() {
        // Create a valid placeholder image using raw data (1x1 GIF)
        byte[] data = new byte[] {
            (byte)0x47, (byte)0x49, (byte)0x46, (byte)0x38, (byte)0x39, (byte)0x61, (byte)0x01, (byte)0x00,
            (byte)0x01, (byte)0x00, (byte)0x80, (byte)0x00, (byte)0x00, (byte)0xff, (byte)0xff, (byte)0xff,
            (byte)0x00, (byte)0x00, (byte)0x00, (byte)0x2c, (byte)0x00, (byte)0x00, (byte)0x00, (byte)0x00,
            (byte)0x01, (byte)0x00, (byte)0x01, (byte)0x00, (byte)0x00, (byte)0x02, (byte)0x02, (byte)0x44,
            (byte)0x01, (byte)0x00, (byte)0x3b
        };
        EncodedImage placeholder = EncodedImage.create(data);

        String url = "http://example.com/image.png";

        // Setup mock network response
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(url, 200, "OK", data);

        URLImage img = URLImage.createToStorage(placeholder, "storageKey", url, URLImage.RESIZE_SCALE);

        // This should trigger download

        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {}

        // Mock a different response (another valid image, same 1x1 GIF for simplicity)
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(url, 200, "OK", data);

        URLImage img2 = URLImage.createToStorage(placeholder, "storageKey2", url, URLImage.RESIZE_SCALE);
        img2.fetch();

        // Until it is stored: a request that is still on its way after this test
        // is in the queue that the next one expects to be empty. The wait ends before
        // EDTTestInterceptor gives up on the test, and on the EDT with it.
        long end = System.currentTimeMillis() + 3500;
        while (!(com.codename1.io.Storage.getInstance().exists("storageKey2")
                && NetworkManager.getInstance().isQueueIdle()) && System.currentTimeMillis() < end) {
            com.codename1.ui.DisplayTest.flushEdt();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {}
        }
        assertTrue(com.codename1.io.Storage.getInstance().exists("storageKey2"), "the image was not downloaded");
        assertTrue(NetworkManager.getInstance().isQueueIdle(), "a request was still on its way");
        com.codename1.ui.DisplayTest.flushEdt();
    }

    @FormTest
    public void testCachedImage() {
        EncodedImage placeholder = createPlaceholder();
        String url = "http://example.com/cached.png";

        // Mock response
        byte[] data = new byte[] {
            (byte)0x47, (byte)0x49, (byte)0x46, (byte)0x38, (byte)0x39, (byte)0x61, (byte)0x01, (byte)0x00,
            (byte)0x01, (byte)0x00, (byte)0x80, (byte)0x00, (byte)0x00, (byte)0xff, (byte)0xff, (byte)0xff,
            (byte)0x00, (byte)0x00, (byte)0x00, (byte)0x2c, (byte)0x00, (byte)0x00, (byte)0x00, (byte)0x00,
            (byte)0x01, (byte)0x00, (byte)0x01, (byte)0x00, (byte)0x00, (byte)0x02, (byte)0x02, (byte)0x44,
            (byte)0x01, (byte)0x00, (byte)0x3b
        };
        TestCodenameOneImplementation.getInstance().addNetworkMockResponse(url, 200, "OK", data);

        // The cache URLImage reads is Storage, under the key it was given. This
        // used to write FileSystemStorage, so the cache was always missed and a
        // real download started: its cache check runs as a background task and
        // queues the request only afterwards, so the network queue could look
        // idle before the request arrived and the test failed on CI after 36ms.
        java.io.OutputStream os = null;
        try {
            os = com.codename1.io.Storage.getInstance().createOutputStream("cachedKey");
            os.write(data);
        } catch (java.io.IOException err) {
            Assertions.fail(err);
        } finally {
            com.codename1.io.Util.cleanup(os);
        }

        URLImage img = URLImage.createToStorage(placeholder, "cachedKey", url, URLImage.RESIZE_SCALE);

        Assertions.assertNotNull(img.getImage());

        Image buffer = Image.createImage(10, 10);
        buffer.getGraphics().drawImage(img, 0, 0);

        // A cached image loads synchronously and asks the network for nothing,
        // so no request can leak into the next test's queue.
        Assertions.assertArrayEquals(data, img.getImageData(), "the cached image was not loaded from Storage");
        Assertions.assertTrue(com.codename1.io.NetworkManager.getInstance().isQueueIdle(),
                "a cached image must not start a download");
    }
}
