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
package com.codenameone.developerguide.snippets.sync;

import com.codename1.io.Util;
import com.codename1.orm.EntityManager;
import com.codename1.orm.session.Session;
import com.codename1.orm.sync.EditConflict;
import com.codename1.orm.sync.EditedRow;
import com.codename1.orm.sync.EntitySync;
import com.codename1.orm.sync.EntitySyncListener;
import com.codename1.orm.sync.RefusedEdit;
import java.io.IOException;
import java.util.List;
import com.codename1.security.Hash;

/** The offline chapter's examples, compiled so they cannot drift. */
public final class OfflineSyncSnippets {
    private OfflineSyncSnippets() {
    }

    public static EntitySync open(String user, String server, final Runnable refresh) throws IOException {
// tag::offline-sync-open[]
// One database for each user. Any name is a file name as a hash.
String name = "work-" + Hash.toHex(Hash.sha256(user.getBytes("UTF-8")));
EntityManager entities = EntityManager.open(name);
EntitySync sync;
try {
    Session session = entities.openSession();
    try {
        session.createTables();
    } finally {
        session.close();
    }
    sync = EntitySync.open(entities, server + "/sync", user);
} catch (IOException | RuntimeException failure) {
    entities.close();
    throw failure;
}
sync.addListener(new EntitySyncListener() {
    @Override
    public void rowsChanged(List<Class<?>> changed) {
        refresh.run();   // something arrived: read the screen's rows again
    }

    @Override
    public void statusChanged(EntitySync source) {
        // pending, refused or conflicting edits changed, or a sync began or ended
    }
});
sync.start();
// end::offline-sync-open[]
        return sync;
    }

    public static void edit(EntityManager entities, String id) {
// tag::offline-sync-edit[]
Session session = entities.openSession();
try {
    session.beginTransaction();
    WorkOrder order = session.find(WorkOrder.class, id);
    if (order != null) {   // the office may have given it to somebody else
        order.status = "DONE";
        order.notes = "Replaced the pump seal";
    }
    session.commitTransaction();
} finally {
    session.close();       // rolls back what was not committed
}
// end::offline-sync-edit[]
    }

    public static void settle(EntitySync sync) throws IOException {
// tag::offline-sync-settle[]
for (RefusedEdit edit : sync.getRefused()) {
    String why = edit.getReason();           // the server's words
    for (EditedRow row : edit.getRows()) {
        for (String field : row.getFields()) {
            Object wanted = row.getNewValue(field);
        }
    }
    sync.discard(edit);                      // or correct the rows and sync.retry(edit)
}
for (EditConflict conflict : sync.getConflicts()) {
    if (conflict.getKind() == EditConflict.Kind.FIELD) {
        Object mine = conflict.getDeviceValue();
        Object theirs = conflict.getServerValue();
    } else {                                 // one side deleted the row
        for (String field : conflict.getRowFields()) {
            Object written = conflict.getRowValue(field);
        }
    }
    sync.dismiss(conflict);                  // or sync.keepDevice(conflict)
}
// end::offline-sync-settle[]
    }

    public static void photo(EntitySync sync, EntityManager entities, String id, byte[] jpeg)
            throws IOException {
// tag::offline-sync-file[]
String reference = sync.files().add(jpeg);
Session session = entities.openSession();
try {
    session.beginTransaction();
    WorkOrder order = session.find(WorkOrder.class, id);
    if (order != null) {
        order.photo = reference;
    }
    session.commitTransaction();
} finally {
    session.close();
}
// end::offline-sync-file[]
    }

    public static WorkOrder create(Session session, String user) {
// tag::offline-sync-create[]
session.beginTransaction();
WorkOrder order = new WorkOrder();
order.id = Util.getUUID();
order.technician = user;
session.persist(order);
session.commitTransaction();
// end::offline-sync-create[]
        return order;
    }
}
