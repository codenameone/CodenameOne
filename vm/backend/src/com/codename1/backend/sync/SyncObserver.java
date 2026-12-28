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

import com.codename1.backend.log.Logger;
import com.codename1.impl.backend.BackendAccess;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.RowChange;
import com.codename1.impl.orm.RowObserver;
import com.codename1.impl.orm.SessionImpl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/// Hears what sessions write and has [SyncLog] record it when the database is
/// about to commit: for a session of its own that is at its commit, and for one
/// inside a `@Transactional` method at the end of the method that began the
/// transaction, once for all of its sessions.
///
/// It is there before the rules are, since beans may store rows while the
/// server starts. Those are kept until [#serve] and recorded then. A session
/// keeps the observer it was opened with, so the same one goes on afterwards.
///
/// Every session of the process has it, and there may be several databases, each
/// with a recorder of its own. What is written to one that has none is kept until
/// it gets one, a limited number of rows once another has: that one may never.
final class SyncObserver implements RowObserver {
    /// Who records, and for whom.
    interface Recorder {
        SyncLog log();

        /// Records rows whose transaction committed without it.
        void late(Collection<SyncLog.Row> rows);
    }

    /// How many rows are kept for a database without a recorder once another one
    /// has one, or had.
    static final int MAX_EARLY = 50000;

    private static final Logger LOG = Logger.getLogger(SyncObserver.class);
    private final Object gate = new Object();
    private final Map<Object, Map<String, SyncLog.Row>> early
            = new WeakHashMap<Object, Map<String, SyncLog.Row>>();
    private final Map<Object, Recorder> recorders = new HashMap<Object, Recorder>();
    /// Whether somebody recorded since the last [#prepare].
    private boolean served;
    /// Where rows were written that nobody records, which is said once of each.
    /// True when there were too many to keep.
    private final Map<Object, Boolean> strangers = new WeakHashMap<Object, Boolean>();

    /// Has `next` record what is written to a database from here on, or nobody
    /// for null; answers who did before.
    Recorder serve(Object source, Recorder next) {
        synchronized (gate) {
            forgetClosed();
            served |= next != null;
            return next == null ? recorders.remove(source) : recorders.put(source, next);
        }
    }

    /// A server is about to start, and what is written until then is for it.
    void prepare() {
        synchronized (gate) {
            forgetClosed();
            served = !recorders.isEmpty();
        }
    }

    /// Lets go of what served databases that were closed.
    void forgetClosed() {
        synchronized (gate) {
            for (Object source : new ArrayList<Object>(recorders.keySet())) {
                if (BackendAccess.get().isClosed(source)) {
                    recorders.remove(source);
                }
            }
        }
    }

    /// The rows written while nobody recorded.
    Collection<SyncLog.Row> take(Object source) {
        synchronized (gate) {
            Map<String, SyncLog.Row> rows = early.remove(source);
            if (Boolean.TRUE.equals(strangers.remove(source))) {
                LOG.error("sync: more than " + MAX_EARLY + " rows were written to a database before its SyncServer"
                        + " was opened, and not all of them were recorded. Call SyncServer.touchAll for its entities");
            }
            return rows == null ? new ArrayList<SyncLog.Row>() : new ArrayList<SyncLog.Row>(rows.values());
        }
    }

    void keep(Object source, Collection<SyncLog.Row> rows) throws IOException {
        Map<String, SyncLog.Row> named = new LinkedHashMap<String, SyncLog.Row>();
        for (SyncLog.Row row : rows) {
            named.put(SyncLog.name(row.model, row.id), row);
        }
        synchronized (gate) {
            Map<String, SyncLog.Row> later = early.remove(source);
            early.put(source, named);
            if (later != null) {
                keep(source, later);
            }
        }
    }

    /// Several writes to one row are one change: from what it was before the
    /// first one.
    private void keep(Object source, Map<String, SyncLog.Row> rows) {
        Map<String, SyncLog.Row> kept = early.get(source);
        if (kept == null) {
            kept = new LinkedHashMap<String, SyncLog.Row>();
            early.put(source, kept);
        }
        for (Map.Entry<String, SyncLog.Row> row : rows.entrySet()) {
            put(kept, row.getKey(), settled(row.getValue()));
        }
    }

    /// A row whose transaction is over by the time it is recorded, so that others
    /// can have seen and moved it.
    private static SyncLog.Row settled(SyncLog.Row row) {
        return row.fresh ? new SyncLog.Row(row.model, row.id, row.before, false) : row;
    }

    /// Adds a row unless it is there. One of which it is not known what it was
    /// before says less than a later one of which it is.
    private static void put(Map<String, SyncLog.Row> rows, String name, SyncLog.Row row) {
        SyncLog.Row first = rows.get(name);
        if (first == null || first.before == null && !first.fresh && row.before != null) {
            rows.put(name, row);
        }
    }

    /// Whether what is written to this database is recorded, or will be once sync
    /// is open.
    boolean hears(Object source) {
        synchronized (gate) {
            forgetClosed();
            return recorders.isEmpty() || recorders.containsKey(source);
        }
    }

    /// Keeps rows for the next [#take], and answers null, when nobody records.
    Recorder keepOrRecorder(Object source, Map<String, SyncLog.Row> rows) {
        synchronized (gate) {
            Recorder recorder = recorders.get(source);
            if (recorder != null || rows.isEmpty()) {
                return recorder;
            }
            // Nobody misses a server that was stopped.
            forgetClosed();
            if (!recorders.isEmpty() && !strangers.containsKey(source)) {
                strangers.put(source, Boolean.FALSE);
                LOG.warn("sync: " + rows.keySet().iterator().next() + " was written through a pool or connection"
                        + " that has no SyncServer, so devices are not told unless one is opened with it");
            }
            Map<String, SyncLog.Row> kept = early.get(source);
            if (!served || (kept == null ? 0 : kept.size()) + rows.size() <= MAX_EARLY) {
                keep(source, rows);
            } else {
                strangers.put(source, Boolean.TRUE);
            }
            return null;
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
                put(rows, SyncLog.name(row.model, row.id), row);
            }
        }

        @Override
        public void record() throws IOException {
            recorder = observer.keepOrRecorder(sql.source(), rows);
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
            Recorder now = observer.keepOrRecorder(sql.source(), new LinkedHashMap<String, SyncLog.Row>());
            if (now != null) {
                List<SyncLog.Row> late = new ArrayList<SyncLog.Row>();
                for (SyncLog.Row row : rows.values()) {
                    late.add(settled(row));
                }
                now.late(late);
            }
        }
    }
}
