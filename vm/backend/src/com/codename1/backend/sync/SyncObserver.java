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

import com.codename1.impl.backend.BackendAccess;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Hears what sessions write and has [SyncLog] record it when the database is
/// about to commit: for a session of its own that is at its commit, and for one
/// inside a `@Transactional` method at the end of the method that began the
/// transaction, once for all of its sessions.
///
/// It is there before the rules are, since beans may store rows while the
/// server starts. Those are kept until [#serve] and recorded then. A session
/// keeps the observer it was opened with, so the same one goes on afterwards.
final class SyncObserver implements RowObserver {
    /// Who records, and for whom.
    interface Recorder {
        SyncLog log();

        /// Records rows whose transaction committed without it.
        void late(Collection<SyncLog.Row> rows);
    }

    private final Object gate = new Object();
    private final Map<String, SyncLog.Row> early = new LinkedHashMap<String, SyncLog.Row>();
    private Recorder recorder;

    /// Has `next` record from here on; answers who did before.
    Recorder serve(Recorder next) {
        synchronized (gate) {
            Recorder before = recorder;
            recorder = next;
            return before;
        }
    }

    /// The rows written while nobody recorded.
    Collection<SyncLog.Row> take() {
        synchronized (gate) {
            List<SyncLog.Row> rows = new ArrayList<SyncLog.Row>(early.values());
            early.clear();
            return rows;
        }
    }

    void keep(Collection<SyncLog.Row> rows) throws IOException {
        synchronized (gate) {
            for (SyncLog.Row row : rows) {
                early.put(SyncLog.name(row.model, row.id), row);
            }
        }
    }

    /// Keeps rows for the next [#take], and answers null, when nobody records.
    Recorder keepOrRecorder(Map<String, SyncLog.Row> rows) {
        synchronized (gate) {
            if (recorder == null) {
                early.putAll(rows);
            }
            return recorder;
        }
    }

    @Override
    public Object beforeCommit(SessionImpl session, List<RowChange> changes) throws IOException {
        List<SyncLog.Row> rows = new ArrayList<SyncLog.Row>();
        for (RowChange change : changes) {
            rows.add(new SyncLog.Row(change.model, change.key(), change.before, change.before == null));
        }
        return touched(session, rows);
    }

    /// As [#beforeCommit], for rows that something else wrote.
    Object touched(SessionImpl session, Collection<SyncLog.Row> rows) throws IOException {
        BackendSqlAccess sql = (BackendSqlAccess) session.sqlAccess();
        Batch batch;
        if (sql.isJoined()) {
            BackendAccess access = BackendAccess.get();
            BackendAccess.CommitStep step = access.commitStep();
            if (step instanceof Batch) {
                batch = (Batch) step;
            } else {
                batch = new Batch(this, sql.reading(), session.models());
                access.atCommit(batch);
            }
            batch.add(rows);
            return null;
        }
        batch = new Batch(this, sql.reading(), session.models());
        batch.add(rows);
        batch.record();
        return batch;
    }

    @Override
    public void committed(Object note) {
        if (note != null) {
            ((Batch) note).committed();
        }
    }

    /// What one transaction wrote. A nested scope that rolled back may have left
    /// rows here that were not written after all, which does no harm: what is
    /// recorded is how they are stored.
    private static final class Batch implements BackendAccess.CommitStep {
        private final SyncObserver observer;
        private final BackendSqlAccess sql;
        private final Map<String, EntityModel<?>> models;
        private final Map<String, SyncLog.Row> rows = new LinkedHashMap<String, SyncLog.Row>();
        private Recorder recorder;
        private Collection<String> scopes;

        Batch(SyncObserver observer, BackendSqlAccess sql, Map<String, EntityModel<?>> models) {
            this.observer = observer;
            this.sql = sql;
            this.models = models;
        }

        /// Several writes to one row are one change: from what it was before
        /// the first one.
        void add(Collection<SyncLog.Row> written) throws IOException {
            for (SyncLog.Row row : written) {
                String name = SyncLog.name(row.model, row.id);
                if (!rows.containsKey(name)) {
                    rows.put(name, row);
                }
            }
        }

        @Override
        public void record() throws IOException {
            recorder = observer.keepOrRecorder(rows);
            if (recorder != null) {
                scopes = recorder.log().record(sql, models, rows.values());
            }
        }

        @Override
        public void committed() {
            if (recorder != null) {
                recorder.log().changed(scopes);
                return;
            }
            // Sync may have opened after the rows were kept and before they were
            // committed, and so found none of them.
            Recorder now = observer.keepOrRecorder(new LinkedHashMap<String, SyncLog.Row>());
            if (now != null) {
                now.late(rows.values());
            }
        }
    }
}
