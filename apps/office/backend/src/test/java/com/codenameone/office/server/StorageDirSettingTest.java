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
package com.codenameone.office.server;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.settings.ServerSettings;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The storage directory an administrator stores is where new content goes,
/// and what was written before stays readable.
@BackendTest(properties = {"office.storage.url=file:"})
class StorageDirSettingTest {
    @Autowired
    private Documents documents;
    @Autowired
    private ServerSettings settings;
    @Autowired
    private Accounts accounts;

    private static boolean find(File dir, String name) {
        File[] all = dir.listFiles();
        if (all == null) {
            return false;
        }
        for (File f : all) {
            if (f.getName().equals(name) || f.isDirectory() && find(f, name)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void newContentGoesToTheStoredDirectory() throws Exception {
        // anything written before the first setting (the new account's own content)
        // goes under target/ too, never into the default data/blobs of the source tree
        settings.set("root@office.test", ServerSettings.STORAGE_DIR, "target/stored-blobs-first", false);
        String alice = Http.account(accounts, "alice-dir");
        File first = new File("target/stored-blobs-" + System.nanoTime());
        settings.set("root@office.test", ServerSettings.STORAGE_DIR, first.getPath(), false);
        DocumentDto a = documents.create(alice, "A", "QUJD");
        assertTrue(find(first, a.id() + ".b64"), "new content is written under " + first);
        File second = new File("target/stored-blobs2-" + System.nanoTime());
        settings.set("root@office.test", ServerSettings.STORAGE_DIR, second.getPath(), false);
        DocumentDto b = documents.create(alice, "B", "REVG");
        assertTrue(find(second, b.id() + ".b64"));
        ContentDto old = documents.content(alice, a.id());
        assertEquals("QUJD", old.data());
        assertEquals(3L, a.size());
    }
}
