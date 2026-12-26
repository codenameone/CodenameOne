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
package com.codename1.ai;

import com.codename1.io.FileSystemStorage;
import com.codename1.junit.UITestBase;
import com.codename1.security.Hash;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The model catalog, quota, verification and resume header.
class ModelManagerTest extends UITestBase {
    private static final String DIR = "/models-test/";

    private static void write(String path, byte[] data) throws IOException {
        OutputStream o = FileSystemStorage.getInstance().openOutputStream(path);
        o.write(data);
        o.close();
    }

    @Test
    void readsACatalogAndSkipsBadEntries() throws Exception {
        ModelManager m = new ModelManager(DIR);
        int n = m.loadCatalog("{\"models\":[{\"id\":\"tiny\",\"name\":\"Tiny\","
                + "\"url\":\"https://example.com/t.gguf\",\"size\":1000,\"sha256\":\"AB\"},"
                + "{\"id\":\"../evil\",\"url\":\"https://x\"},{\"id\":\"nourl\"}]}");
        assertEquals(1, n);
        ModelManager.ModelInfo t = m.getModel("tiny");
        assertEquals(1000, t.size);
        assertEquals("ab", t.sha256);
        assertFalse(ModelManager.validId("a/b"));
        assertThrows(IllegalArgumentException.class, () -> m.getModelPath("a/b"));
    }

    @Test
    void quotaAndSpaceRefuseADownload() {
        ModelManager m = new ModelManager(DIR);
        m.addToCatalog(new ModelManager.ModelInfo("big", "Big", "https://example.com/b",
                null, 100000, null));
        m.setQuota(1000);
        assertNotNull(m.checkCanDownload("big"));
        m.setQuota(0);
        assertNull(m.checkCanDownload("big"));
        // the test file system has 512 KB free
        m.addToCatalog(new ModelManager.ModelInfo("huge", "Huge", "https://example.com/h",
                null, 10L * 1024 * 1024, null));
        assertNotNull(m.checkCanDownload("huge"));
        assertNotNull(m.checkCanDownload("missing"));
    }

    @Test
    void verifiesBeforeInstalling() throws Exception {
        byte[] data = "model bytes".getBytes("UTF-8");
        String good = Hash.toHex(Hash.sha256(data));
        ModelManager m = new ModelManager(DIR);
        m.addToCatalog(new ModelManager.ModelInfo("ok", null, "https://e/ok", good, 0, null));
        m.addToCatalog(new ModelManager.ModelInfo("bad", null, "https://e/bad", "00", 0,
                null));
        FileSystemStorage.getInstance().mkdir(DIR);
        write(m.partPath("ok"), data);
        write(m.partPath("bad"), data);
        assertEquals(data.length, m.getDownloadedBytes("ok"));
        assertEquals(2L * data.length, m.getUsedBytes());
        assertEquals(m.getModelPath("ok"), m.finish("ok"));
        assertTrue(m.isInstalled("ok"));
        assertThrows(IOException.class, () -> m.finish("bad"));
        assertFalse(m.isInstalled("bad"));
        assertEquals(0, m.getDownloadedBytes("bad"));
        m.delete("ok");
        assertFalse(m.isInstalled("ok"));
    }

    @Test
    void resumesFromThePartialFile() throws Exception {
        ModelManager m = new ModelManager(DIR);
        ModelManager.ModelInfo info = new ModelManager.ModelInfo("res", null,
                "https://example.com/r", null, 0, null);
        m.addToCatalog(info);
        FileSystemStorage.getInstance().mkdir(DIR);
        write(m.partPath("res"), new byte[42]);
        ModelManager.Fetch f = (ModelManager.Fetch) m.newRequest(info, null, null);
        assertEquals(42, f.getOffset());
    }

    // A partial file already whole asked for the bytes after its end, was answered 416 on
    // every try and never installed; a cut or misplaced body with no digest was installed as
    // the model.
    @Test
    void onlyAWholeFileInTheRightPlaceIsInstalled() throws Exception {
        ModelManager m = new ModelManager(DIR);
        ModelManager.ModelInfo info = new ModelManager.ModelInfo("whole", null,
                "https://example.com/w", null, 10, null);
        m.addToCatalog(info);
        FileSystemStorage.getInstance().mkdir(DIR);
        write(m.partPath("whole"), new byte[10]);
        assertEquals(0, ((ModelManager.Fetch) m.newRequest(info, null, null)).getOffset(),
                "a whole partial file is fetched again rather than asked past its end");

        write(m.partPath("whole"), new byte[4]);
        final ModelManager.Fetch f = (ModelManager.Fetch) m.newRequest(info, null, null);
        assertEquals(4, f.getOffset());
        assertThrows(IOException.class, () -> f.store(new ByteArrayInputStream(new byte[6]), 206,
                "bytes 0-5/10"), "a range that is not the one asked for");
        assertThrows(IOException.class, () -> f.store(new ByteArrayInputStream(new byte[3]), 206,
                "bytes 4-6/10"), "a body cut short");
        assertFalse(m.isInstalled("whole"));

        write(m.partPath("whole"), new byte[4]);
        ModelManager.Fetch g = (ModelManager.Fetch) m.newRequest(info, null, null);
        assertEquals(m.getModelPath("whole"), g.store(new ByteArrayInputStream(new byte[6]), 206,
                "bytes 4-9/10"));
        assertTrue(m.isInstalled("whole"));
        m.delete("whole");
    }
}
