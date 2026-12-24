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

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.server.quota.Payer;
import com.codenameone.office.server.quota.QuotaExceededException;
import com.codenameone.office.server.quota.StorageAccount;
import com.codenameone.office.server.quota.StorageAccountRepository;
import com.codenameone.office.server.quota.StoragePlans;
import com.codenameone.office.server.quota.StorageUsageRepository;
import com.codenameone.office.server.scim.GroupInfo;
import com.codenameone.office.server.scim.GroupInfoRepository;
import com.codenameone.office.server.scim.GroupMember;
import com.codenameone.office.server.scim.GroupMemberRepository;
import com.codenameone.office.server.scim.ScimGroup;
import com.codenameone.office.server.scim.ScimGroupRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Storage accounts: who pays for a document, what is counted, and what is refused.
/// The free tier is 1000 bytes here so a few characters of Base64 reach it.
@BackendTest(properties = {"office.quota.free=1000"})
class StorageAccountingTest {
    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository rows;
    @Autowired
    private DocumentShareRepository shares;
    @Autowired
    private StoragePlans plans;
    @Autowired
    private StorageAccountRepository accounts;
    @Autowired
    private StorageUsageRepository usage;
    @Autowired
    private ScimGroupRepository scimGroups;
    @Autowired
    private GroupInfoRepository infos;
    @Autowired
    private GroupMemberRepository members;

    @AfterEach
    void noRace() {
        documents.setFoldRace(null);
        documents.setSaveRace(null);
    }

    private static String bytes(int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            b.append('A');
        }
        return b.toString();
    }

    private void group(String id, String parent) {
        ScimGroup g = new ScimGroup();
        g.setId(id);
        g.setDisplayName("Group " + id);
        scimGroups.insert(g);
        GroupInfo i = new GroupInfo();
        i.setId(id);
        i.setParentId(parent);
        infos.insert(i);
    }

    private void join(String groupId, String user) {
        GroupMember m = new GroupMember();
        m.setId(groupId + "/" + user);
        m.setGroupId(groupId);
        m.setUsername(user);
        members.insert(m);
    }

    private void grant(String kind, String owner, long quota, long paidUntil) {
        StorageAccount a = new StorageAccount();
        a.setId(StorageAccount.key(kind, owner));
        a.setOwnerKind(kind);
        a.setOwnerId(owner);
        a.setQuotaBytes(quota);
        a.setPaidUntil(paidUntil);
        a.setPlan("test");
        if (accounts.findById(a.getId()) == null) {
            accounts.insert(a);
        } else {
            accounts.save(a);
        }
    }

    /// The counter of `owner`'s payer equals what a recount from the rows finds.
    private void assertCountedRight(String owner) throws Exception {
        String key = plans.resolve(owner).getKey();
        long counted = plans.used(key);
        Long recounted = documents.recountStorage().get(key);
        assertEquals(recounted == null ? 0L : recounted.longValue(), counted, "the counter matches a recount");
        assertEquals(counted, plans.used(key));
    }

    @Test
    void theNearestAccountPays() throws Exception {
        String u = "nearest@x.test";
        group("c1", "");
        group("d1", "c1");
        group("t1", "d1");
        join("t1", u);
        Payer p = plans.resolve(u);
        assertEquals(Payer.FREE + u, p.getKey());
        assertEquals(1000L, p.getQuotaBytes());

        grant(StorageAccount.ORG, "", 50000, 0);
        assertEquals("org:", plans.resolve(u).getKey());
        // the division above the team pays before the organization
        grant(StorageAccount.GROUP, "d1", 5000, 0);
        assertEquals("group:d1", plans.resolve(u).getKey());
        grant(StorageAccount.GROUP, "t1", 3000, 0);
        assertEquals("group:t1", plans.resolve(u).getKey());
        grant(StorageAccount.USER, u, 2000, 0);
        assertEquals("user:" + u, plans.resolve(u).getKey());
        // a lapsed plan covers nobody: the team pays again
        grant(StorageAccount.USER, u, 2000, System.currentTimeMillis() - 1000);
        assertEquals("group:t1", plans.resolve(u).getKey());
        grant(StorageAccount.GROUP, "t1", 3000, System.currentTimeMillis() - 1000);
        assertEquals("group:d1", plans.resolve(u).getKey());
        accounts.deleteById("org:");
    }

    @Test
    void ofSeveralGroupsTheLargestQuotaPays() throws Exception {
        String u = "several@x.test";
        group("g1", "");
        group("g2", "");
        group("g3", "");
        join("g1", u);
        join("g2", u);
        join("g3", u);
        grant(StorageAccount.GROUP, "g1", 3000, 0);
        grant(StorageAccount.GROUP, "g2", 8000, 0);
        assertEquals("group:g2", plans.resolve(u).getKey());
        grant(StorageAccount.GROUP, "g3", -1, 0);
        assertEquals("group:g3", plans.resolve(u).getKey());
    }

    @Test
    void aSharedDocumentsEditorWritesAgainstTheOwnersAccount() throws Exception {
        String owner = "owner-share@x.test";
        String editor = "editor-share@x.test";
        String id = documents.create(owner, "Shared", bytes(400), false).id();
        DocumentShare s = new DocumentShare();
        s.setId(DocumentShare.key(id, editor));
        s.setDocumentId(id);
        s.setUsername(editor);
        s.setRole(Documents.EDITOR);
        shares.insert(s);
        // the editor has a whole free tier of their own, and it does not matter
        grant(StorageAccount.USER, editor, -1, 0);
        QuotaExceededException full = assertThrows(QuotaExceededException.class,
                () -> documents.save(editor, id, new ContentDto("Shared", bytes(1200))));
        Map body = Json.parseObject(full.getReason());
        assertEquals("quota", body.get("error"));
        assertEquals(Payer.FREE + owner, body.get("accountId"));
        assertEquals(400L, ((Number) body.get("usedBytes")).longValue());
        // only the owner (or an administrator) can buy the owner more room
        assertEquals(Boolean.FALSE, body.get("canUpgrade"));
        documents.save(editor, id, new ContentDto("Shared", bytes(900)));
        assertEquals(900L, plans.used(Payer.FREE + owner));
        assertEquals(0L, plans.used("user:" + editor));
    }

    @Test
    void overQuotaIsRefusedAndTrashingFreesSpace() throws Exception {
        String owner = "full@x.test";
        String first = documents.create(owner, "One", bytes(600), false).id();
        QuotaExceededException full = assertThrows(QuotaExceededException.class,
                () -> documents.create(owner, "Two", bytes(600), false));
        assertEquals(413, full.getStatus());
        Map body = Json.parseObject(full.getReason());
        assertEquals(1000L, ((Number) body.get("quotaBytes")).longValue());
        assertEquals(600L, ((Number) body.get("requestedBytes")).longValue());
        assertEquals(Boolean.TRUE, body.get("canUpgrade"));
        assertEquals("user", body.get("accountKind"));
        // shrinking always works, and so does trashing, which frees the space
        documents.save(owner, first, new ContentDto("One", bytes(500)));
        documents.delete(owner, first);
        assertEquals(0L, plans.used(Payer.FREE + owner));
        String second = documents.create(owner, "Two", bytes(600), false).id();
        // restoring would grow past the quota again
        assertThrows(QuotaExceededException.class, () -> documents.restore(owner, first));
        documents.delete(owner, second);
        documents.restore(owner, first);
        assertCountedRight(owner);
    }

    @Test
    void sessionBlobsCountAgainstTheAccount() throws Exception {
        String owner = "blobs-acct@x.test";
        String id = documents.create(owner, "Clip", bytes(100), false).id();
        documents.putBlob(owner, id, "clip-a.0", new byte[500]);
        assertEquals(600L, plans.used(Payer.FREE + owner));
        QuotaExceededException full = assertThrows(QuotaExceededException.class,
                () -> documents.putBlob(owner, id, "clip-a.1", new byte[500]));
        assertEquals("quota", Json.parseObject(full.getReason()).get("error"));
        // replacing a blob with a smaller one frees space
        documents.putBlob(owner, id, "clip-a.0", new byte[100]);
        assertEquals(200L, plans.used(Payer.FREE + owner));
        assertCountedRight(owner);
    }

    @Test
    void aFoldRaceCountsOnce() throws Exception {
        grant(StorageAccount.USER, "race@x.test", -1, 0);
        String owner = "race@x.test";
        String id = documents.create(owner, "Race", officeFile(), false).id();
        List<String> lines = typed("Hello", " world");
        documents.appendOps(id, lines.get(0));
        boolean[] raced = new boolean[1];
        documents.setFoldRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                try {
                    documents.appendOps(id, lines.get(1));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.fold(id);
        assertTrue(raced[0], "the append landed inside the fold, which then retried");
        documents.setFoldRace(null);
        assertCountedRight(owner);
        documents.fold(id);
        assertCountedRight(owner);
    }

    @Test
    void aSaveRaceCountsOnce() throws Exception {
        String owner = "save-race@x.test";
        String id = documents.create(owner, "Race", bytes(100), false).id();
        boolean[] raced = new boolean[1];
        documents.setSaveRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                try {
                    documents.save(owner, id, new ContentDto("Race", bytes(300)));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.save(owner, id, new ContentDto("Race", bytes(200)));
        assertTrue(raced[0], "the inner save landed between the outer one's read and write");
        assertEquals(200L, plans.used(Payer.FREE + owner));
        assertCountedRight(owner);
    }

    @Test
    void aRecountFindsRowsWrittenBeforeAccounting() throws Exception {
        String owner = "legacy@x.test";
        // a row from before storage accounts: nothing charged it
        OfficeDocument old = new OfficeDocument();
        old.setId("legacy-" + System.nanoTime());
        old.setOwner(owner);
        old.setTitle("Old");
        old.setData(bytes(2000));
        old.setUpdatedAt(Instant.now());
        rows.insert(old);
        assertEquals(0L, plans.used(Payer.FREE + owner));
        documents.recountStorage();
        assertEquals(2000L, plans.used(Payer.FREE + owner));
        // over the free tier: it still reads and shrinks, but cannot grow
        assertThrows(QuotaExceededException.class, () -> documents.create(owner, "New", bytes(10), false));
        assertEquals(bytes(2000), documents.content(owner, old.getId()).data());
        documents.save(owner, old.getId(), new ContentDto("Old", bytes(1500)));
        assertEquals(1500L, plans.used(Payer.FREE + owner));
        assertFalse(plans.accounts().isEmpty() && plans.resolve(owner).getQuotaBytes() < 0);
    }

    @Test
    void deletingAnAccountForgetsItsPlanAndCounters() throws Exception {
        String owner = "leaving@x.test";
        documents.create(owner, "Free", bytes(100), false);
        grant(StorageAccount.USER, owner, 5000, 0);
        // what granting through the admin endpoint does: earlier documents move over
        documents.recountStorage();
        documents.create(owner, "Paid", bytes(100), false);
        assertEquals(200L, plans.used("user:" + owner));
        documents.deleteAllOf(owner);
        assertNull(accounts.findById("user:" + owner), "a re-registered address does not inherit the plan");
        assertNull(usage.findById("user:" + owner));
        assertNull(usage.findById(Payer.FREE + owner));
    }

    private static String officeFile() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("manifest.txt"));
            zip.write("title Race\nroot document\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static List<String> typed(String first, String second) {
        CollabDocument doc = new CollabDocument("bob");
        List<Op> ops = new ArrayList<Op>();
        doc.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                ops.add(op);
            }
        });
        doc.getText("t").insert(0, first);
        List<String> out = new ArrayList<String>();
        out.add(OpCodec.encodeAll(new ArrayList<Op>(ops)));
        ops.clear();
        doc.getText("t").insert(first.length(), second);
        out.add(OpCodec.encodeAll(ops));
        return out;
    }
}
