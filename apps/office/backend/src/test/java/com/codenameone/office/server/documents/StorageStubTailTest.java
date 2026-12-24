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
package com.codenameone.office.server.documents;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.server.quota.Payer;
import com.codenameone.office.server.quota.StoragePlans;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Stubs keep reading as the store tail grows a second form: `\t<dir>` and no tail
/// as before, and `\tacct:<id>` for an account's own store, which for a hosted (or
/// removed) account is the server's own.
@BackendTest(properties = {"office.storage.url=file:", "office.storage.dir=target/stub-tail-blobs",
        "office.quota.free=-1"})
class StorageStubTailTest {
    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository rows;
    @Autowired
    private StoragePlans plans;

    @Test
    void everyStubFormReads() throws Exception {
        String owner = "tail@x.test";
        String content = "QUJDREVGR0g=";
        String id = documents.create(owner, "Tail", content, false).id();
        OfficeDocument row = rows.findById(id);
        String stub = row.getData();
        assertTrue(stub.startsWith("@" + content.length() + ":") && stub.indexOf('\t') < 0,
                "a hosted account writes the stub written before accounts: " + stub);
        assertEquals(content.length(), plans.used(Payer.FREE + owner));

        // the configured directory named explicitly, as a stub written under a stored
        // directory setting does
        row.setData(stub + "\ttarget/stub-tail-blobs");
        rows.save(row);
        assertEquals(content, documents.content(owner, id).data());

        // an account tail: the old code read it as a directory and found nothing there
        row = rows.findById(id);
        row.setData(stub + "\t" + StoragePlans.ACCOUNT_TAIL + "user:" + owner);
        rows.save(row);
        assertEquals(content, documents.content(owner, id).data());
        documents.recountStorage();
        assertEquals(content.length(), plans.used(Payer.FREE + owner));
    }
}
