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
package com.codenameone.office.ai;

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/// The model catalog moved out of core into the app; downloads go through core's ModelCache.
@CodenameOneTest
public class ModelCatalogTest {
    // An entry with an unsafe id or no address is skipped, not offered for download.
    @Test
    public void theCatalogKeepsOnlyModelsItCanFetch() throws Exception {
        String id = "catalog-" + System.nanoTime();
        int n = ModelCatalog.load("{\"models\":[{\"id\":\"" + id + "\",\"name\":\"Tiny\",\"url\":"
                + "\"https://models.example.com/tiny.gguf\",\"size\":1024,\"license\":\"MIT\"},"
                + "{\"id\":\"../escape\",\"url\":\"https://x.example.com/a\"},{\"id\":\"no-url\"}]}");
        assertEquals(1, n);
        ModelCatalog.Model m = null;
        for (ModelCatalog.Model x : ModelCatalog.models()) {
            if (x.id.equals(id)) {
                m = x;
            }
        }
        assertNotNull(m);
        assertEquals("Tiny", m.name);
        assertEquals(1024, m.size);
        assertNull(ModelCatalog.checkCanDownload(id), "a kilobyte fits");
        assertNotNull(ModelCatalog.checkCanDownload("unknown-" + id));
    }

    // Installed means downloaded and still on disk; a file that went away is not a model.
    @Test
    public void aModelWhoseFileWentAwayIsNotInstalled() {
        String id = "gone-" + System.nanoTime();
        assertFalse(ModelCatalog.isInstalled(id));
        Preferences.set("office.ai.model." + id, "/nowhere/" + id + ".tflite");
        try {
            assertFalse(ModelCatalog.isInstalled(id));
            assertThrows(IllegalStateException.class, () -> ModelCatalog.createClient(id));
        } finally {
            Preferences.delete("office.ai.model." + id);
        }
    }
}
