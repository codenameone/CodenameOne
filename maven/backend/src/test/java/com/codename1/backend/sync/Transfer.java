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
package com.codename1.backend.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.impl.orm.sync.FileStore;
import com.codename1.orm.session.Session;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/// A picture goes from one device to the server and from there to another, in
/// parts, of which one answer is lost on the way.
///
/// [SyncFilesTest] runs it, and BackendSyncTest in vm/tests translates this very
/// source and runs it as a native program.
public final class Transfer {
    private static final List<String> NONE = Collections.<String>emptyList();
    private static final long MAX = 10L * 1024 * 1024;

    private Transfer() {
    }

    public static void run(String engine) throws Exception {
        final Fixture db = new Fixture(engine);
        try {
            Fixture.Rules rules = new Fixture.Rules();
            SyncServer server = SyncServer.open(db.entities, rules);
            SyncFiles files = new SyncFiles(db.entities);
            Session office = db.entities.openSession();
            office.beginTransaction();
            Job job = new Job();
            job.id = "j1";
            job.tech = "ann";
            office.persist(job);
            office.commitTransaction();
            office.close();

            Device phone = new Device("ann");
            Device tablet = new Device("ann");
            try {
                final byte[] content = new byte[2 * FileStore.PART + 99];
                new Random(7).nextBytes(content);
                phone.settle(server);
                final String ref = phone.files(f -> f.add(content));
                phone.edit(session -> {
                    Check check = new Check();
                    check.id = "c1";
                    check.job = "j1";
                    check.photo = ref;
                    session.persist(check);
                });
                phone.settle(server);
                boolean lost = false;
                for (FileStore.Part part = next(phone); part != null; part = next(phone)) {
                    final long there = files.put("ann", rules, part.ref, part.start, part.content, MAX);
                    assertTrue(there > 0, "refused: " + there);
                    if (part.start > 0 && !lost) {
                        lost = true;
                        continue;
                    }
                    phone.files(f -> {
                        f.sent(ref, there);
                        return null;
                    });
                }
                assertTrue(lost, "no answer was lost");
                assertTrue(Arrays.equals(content, files.read(ref)), "the server has another file");

                tablet.settle(server);
                assertEquals(ref, tablet.files(f -> f.nextDownload(NONE)));
                while (!tablet.files(f -> Boolean.valueOf(f.isHere(ref))).booleanValue()) {
                    final byte[] part = files.get("ann", rules, ref,
                            tablet.files(f -> Long.valueOf(f.have(ref))).longValue());
                    assertTrue(tablet.files(f -> Boolean.valueOf(f.receive(ref, f.have(ref), part))).booleanValue());
                }
                assertTrue(Arrays.equals(content, tablet.files(f -> f.read(ref))), "the tablet has another file");
            } finally {
                phone.close();
                tablet.close();
            }
        } finally {
            db.close();
        }
    }

    private static FileStore.Part next(Device device) throws Exception {
        return device.files(f -> f.nextUpload(NONE));
    }
}
