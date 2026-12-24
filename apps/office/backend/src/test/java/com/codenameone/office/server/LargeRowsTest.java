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
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import com.codenameone.office.server.keys.AccountDevice;
import com.codenameone.office.server.keys.AccountDeviceRepository;
import com.codenameone.office.server.keys.DeviceCertificate;
import com.codenameone.office.server.keys.DeviceCertificateRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Rows as large as real use makes them, stored and read back whole. SQLite
/// ignores declared lengths, so these only mean something on PostgreSQL, MySQL
/// and MariaDB (`apps/office/scripts/test-on-database.sh`): a column declared too
/// small there refuses the row, or on a permissive MySQL truncates it.
@BackendTest
class LargeRowsTest {
    @Autowired
    private AccountDeviceRepository keys;
    @Autowired
    private DeviceCertificateRepository certificates;
    @Autowired
    private OfficeDocumentRepository documents;

    private static String text(int length, int seed) {
        StringBuilder out = new StringBuilder(length);
        for (int iter = 0; iter < length; iter++) {
            out.append((char) ('A' + (seed + iter * 7) % 26));
        }
        return out.toString();
    }

    @Test
    void fiftyDeviceChainAndItsKeyLineSurvive() throws Exception {
        String user = "chain-" + Ids.next() + "@test";
        AccountDevice key = new AccountDevice();
        key.setId(user + "/" + text(64, 3));
        key.setUsername(user);
        key.setSeq(1);
        key.setKeys(text(256 * 1024, 1));
        keys.insert(key);
        for (int iter = 0; iter < 50; iter++) {
            DeviceCertificate c = new DeviceCertificate();
            c.setId(Ids.next());
            c.setUsername(user);
            c.setSeq(iter);
            c.setLine(text(4096, iter));
            certificates.insert(c);
        }
        assertEquals(key.getKeys(), keys.findById(key.getId()).getKeys());
        List<DeviceCertificate> chain = certificates.findByUsername(user);
        assertEquals(50, chain.size());
        for (DeviceCertificate c : chain) {
            assertEquals(text(4096, (int) c.getSeq()), c.getLine());
        }
    }

    @Test
    void aLargeDocumentSurvives() throws Exception {
        OfficeDocument d = new OfficeDocument();
        d.setId(Ids.next());
        d.setOwner("big-" + Ids.next() + "@test");
        // a sealed title at its limit (Documents.MAX_SEALED_TITLE); the column was VARCHAR(200)
        d.setTitle("E1\t" + text(16384 - 3, 2));
        d.setData(text(3 * 1024 * 1024, 3));
        d.setOps(text(1024 * 1024, 4));
        d.setSnapshot(text(1024 * 1024, 5));
        documents.insert(d);
        OfficeDocument back = documents.findById(d.getId());
        assertEquals(d.getTitle(), back.getTitle());
        assertEquals(d.getData(), back.getData());
        assertEquals(d.getOps(), back.getOps());
        assertEquals(d.getSnapshot(), back.getSnapshot());
    }
}
