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
import com.codename1.backend.storage.ObjectInfo;
import com.codename1.backend.storage.ObjectStorage;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.quota.Payer;
import com.codenameone.office.server.quota.QuotaExceededException;
import com.codenameone.office.server.quota.StorageChargeRepository;
import com.codenameone.office.server.quota.StoragePlans;
import com.codenameone.office.server.quota.StorageUsageRepository;
import com.codenameone.office.server.storage.OfficeStorage;
import com.codename1.backend.test.BackendTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The storage ledger's costs and edges: what a relay frame asks the object store,
/// the live-editing grace past a full quota, the first usage row of a payer, the
/// session blobs of a purged document, and the first count of an upgraded install.
/// The free tier is 1000 bytes and the grace 300, so a few lines reach both.
@BackendTest(properties = {"office.quota.free=1000", "office.quota.grace=300"})
class StorageLedgerTest {
    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository rows;
    @Autowired
    private StoragePlans plans;
    @Autowired
    private StorageUsageRepository usage;
    @Autowired
    private StorageChargeRepository charges;
    @Autowired
    private Policies policies;

    /// An object store in memory that counts the reads it is asked for.
    static final class CountingStore implements ObjectStorage {
        final Map<String, byte[]> objects = new TreeMap<String, byte[]>();
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public String getName() {
            return "counting";
        }

        @Override
        public void createBucket(String bucket) {
            // one bucket, always there
        }

        @Override
        public synchronized String putObject(String bucket, String key, byte[] content, String contentType) {
            objects.put(key, content.clone());
            return "etag";
        }

        @Override
        public synchronized byte[] getObject(String bucket, String key) throws IOException {
            reads.incrementAndGet();
            byte[] b = objects.get(key);
            if (b == null) {
                throw new IOException("no " + key);
            }
            return b.clone();
        }

        @Override
        public synchronized ObjectInfo headObject(String bucket, String key) {
            reads.incrementAndGet();
            byte[] b = objects.get(key);
            return b == null ? null : new ObjectInfo(key, b.length, null, "etag", "");
        }

        @Override
        public synchronized void deleteObject(String bucket, String key) {
            objects.remove(key);
        }

        @Override
        public synchronized List<String> listObjects(String bucket, String prefix, int max) {
            List<String> out = new ArrayList<String>();
            for (String k : objects.keySet()) {
                if ((prefix == null || k.startsWith(prefix)) && out.size() < max) {
                    out.add(k);
                }
            }
            return out;
        }

        @Override
        public String presignGet(String bucket, String key, int seconds) {
            return "";
        }

        @Override
        public String presignPut(String bucket, String key, int seconds) {
            return "";
        }

        synchronized int under(String prefix) {
            return listObjects("", prefix, Integer.MAX_VALUE).size();
        }
    }

    @AfterEach
    void reset() throws Exception {
        documents.setBlobStore(null);
        plans.setInsertRace(null);
        plans.setFreeQuota("test", 1000);
    }

    private static String bytes(int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            b.append('A');
        }
        return b.toString();
    }

    /// A sealed operation line of an end-to-end encrypted document, `seq` its id;
    /// the server cannot tell what it does, so it stands for any edit, a deletion too.
    private static String sealed(int seq) {
        return "E1\t" + seq + "@r1\t1\tbob\tops\t1\tAAAA\tBBBB\tCCCC";
    }

    private void assertCountedRight(String owner) throws Exception {
        String key = plans.resolve(owner).getKey();
        long counted = plans.used(key);
        Long recounted = documents.recountStorage().get(key);
        assertEquals(recounted == null ? 0L : recounted.longValue(), counted, "the counter matches a recount");
    }

    @Test
    void aRelayFrameReadsNothingFromTheObjectStore() throws Exception {
        CountingStore store = new CountingStore();
        documents.setBlobStore(OfficeStorage.over(store, "office"));
        String owner = "frames@x.test";
        String id = documents.create(owner, "Frames", "", true).id();
        documents.putBlob(owner, id, "clip.0", new byte[50]);
        store.reads.set(0);
        for (int i = 1; i <= 10; i++) {
            assertEquals(sealed(i) + "\n", documents.appendOps(id, sealed(i), owner));
        }
        assertEquals(0, store.reads.get(), "a relay frame asks the object store nothing");
        assertCountedRight(owner);
    }

    @Test
    void anOverQuotaUserStillEditsLiveWithinTheGrace() throws Exception {
        String owner = "grace@x.test";
        String id = documents.create(owner, "Full", "RTEJ" + bytes(896), true).id();
        // the administrator lowers the free tier under what the owner keeps
        plans.setFreeQuota("test", 800);
        // a save that grows is refused, as before
        assertThrows(QuotaExceededException.class,
                () -> documents.create(owner, "More", bytes(10), false));
        // a live edit -- deleting a word, fixing a typo -- still goes through
        assertEquals(sealed(1) + "\n", documents.appendOps(id, sealed(1), owner));
        // until the account is past its quota by the grace
        StringBuilder frame = new StringBuilder();
        for (int i = 2; i < 40; i++) {
            frame.append(sealed(i)).append('\n');
        }
        String big = frame.toString();
        assertThrows(QuotaExceededException.class, () -> documents.appendOps(id, big, owner));
        assertCountedRight(owner);
    }

    @Test
    void twoFirstWritesForOnePayerBothSucceed() throws Exception {
        String owner = "first-race@x.test";
        boolean[] raced = new boolean[1];
        plans.setInsertRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                try {
                    documents.create(owner, "Other", bytes(50), false);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.create(owner, "One", bytes(70), false);
        assertTrue(raced[0], "the competing first write landed between the read and the insert");
        assertEquals(120L, plans.used(Payer.FREE + owner));
        assertCountedRight(owner);
    }

    @Test
    void purgingADocumentRemovesItsSessionBlobs() throws Exception {
        CountingStore store = new CountingStore();
        documents.setBlobStore(OfficeStorage.over(store, "office"));
        policies.update("root-ledger@office.test", new PolicyDto("", "", "", "", "", "",
                "open", "", true, "allowed", "local", "", false, 1, false, "", ""));
        try {
            String owner = "purge-blobs@x.test";
            String id = documents.create(owner, "Clip", bytes(10), false).id();
            documents.putBlob(owner, id, "clip.0", new byte[20]);
            documents.putBlob(owner, id, "clip.1", new byte[20]);
            assertTrue(store.under("session-blobs/" + id + "/") >= 2);
            documents.delete(owner, id);
            assertTrue(documents.purgeBefore(Instant.now().plusSeconds(3 * 86400L)) >= 1);
            assertEquals(0, store.under("session-blobs/" + id + "/"), "the purge removes the session blobs");
            assertNull(charges.findById(id), "and the ledger row");

            String gone = "deleted-blobs@x.test";
            String other = documents.create(gone, "Clip", bytes(10), false).id();
            documents.putBlob(gone, other, "clip.0", new byte[20]);
            documents.dropData(documents.deleteAllOf(gone));
            assertEquals(0, store.under("session-blobs/" + other + "/"), "deleting the account removes them too");
            assertNull(charges.findById(other));
        } finally {
            policies.update("root-ledger@office.test", new PolicyDto("", "", "", "", "", "",
                    "open", "", true, "allowed", "local", "", false, 0, false, "", ""));
        }
    }

    @Test
    void anUpgradedInstallIsCountedInTheBackgroundAndFailsOpenUntilThen() throws Exception {
        String owner = "legacy@x.test";
        String id = documents.create(owner, "Legacy", bytes(100), false).id();
        // a document stored before storage accounting: bigger than the free tier, and
        // with no ledger row or counter
        OfficeDocument row = rows.findById(id);
        row.setData(bytes(1500));
        rows.save(row);
        charges.deleteById(id);
        usage.deleteById(Payer.FREE + owner);
        plans.markUncounted();
        // the first write neither scans every document nor refuses on a count it does not have
        documents.create(owner, "New", bytes(10), false);
        assertFalse(plans.isCounted(), "the first write did not count every document inline");
        documents.countOnStartup();
        assertTrue(plans.isCounted());
        assertEquals(1510L, plans.used(Payer.FREE + owner));
        assertCountedRight(owner);
    }
}
