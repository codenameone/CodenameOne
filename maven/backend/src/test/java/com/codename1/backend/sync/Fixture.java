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

import com.codename1.backend.DataSource;
import com.codename1.backend.orm.EntityManager;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.orm.session.Session;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.Assumptions;

/// Two synced entities, a job and its checklist, and the rules of a service
/// company: a technician reads their own jobs and the checks of those jobs.
final class Fixture {
    static class Job {
        String id;
        String title;
        String status;
        String tech;
        long used;
        long version;
    }

    static class Check {
        String id;
        String job;
        boolean done;
        String photo;
    }

    static class JobModel extends EntityModel<Job> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("title", "title", Attribute.TEXT, false, false, true, false),
            new Attribute("status", "status", Attribute.TEXT, false, false, true, false),
            new Attribute("tech", "tech", Attribute.TEXT, false, false, true, false),
            new Attribute("used", "used_parts", Attribute.BIGINT, false, false, false, false),
            new Attribute("version", "version", Attribute.BIGINT, false, false, false, true)
        };
        @Override
        public Class<Job> type() {
            return Job.class;
        }
        @Override
        public String table() {
            return "sync_job";
        }
        @Override
        public String syncName() {
            return "Job";
        }
        @Override
        public Attribute[] attributes() {
            return attrs;
        }
        @Override
        public boolean counter(int index) {
            return index == 4;
        }
        @Override
        public boolean syncCounter(int index) {
            return index == 4;
        }
        @Override
        public Job create() {
            return new Job();
        }
        @Override
        public Object get(Job j, int i) {
            switch (i) {
                case 0: return j.id;
                case 1: return j.title;
                case 2: return j.status;
                case 3: return j.tech;
                case 4: return Long.valueOf(j.used);
                default: return Long.valueOf(j.version);
            }
        }
        @Override
        public void set(Job j, int i, Object value) {
            switch (i) {
                case 0: j.id = (String) value; break;
                case 1: j.title = (String) value; break;
                case 2: j.status = (String) value; break;
                case 3: j.tech = (String) value; break;
                case 4: j.used = ((Number) value).longValue(); break;
                default: j.version = ((Number) value).longValue(); break;
            }
        }
    }

    static class CheckModel extends EntityModel<Check> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.TEXT, true, false, false, false),
            new Attribute("job", "job", Attribute.TEXT, false, false, true, false),
            new Attribute("done", "done", Attribute.BOOLEAN, false, false, false, false),
            new Attribute("photo", "photo", Attribute.TEXT, false, false, true, false)
        };
        @Override
        public boolean syncFile(int index) {
            return index == 3;
        }
        @Override
        public Class<Check> type() {
            return Check.class;
        }
        @Override
        public String table() {
            return "sync_check";
        }
        @Override
        public String syncName() {
            return "Check";
        }
        @Override
        public Attribute[] attributes() {
            return attrs;
        }
        @Override
        public Check create() {
            return new Check();
        }
        @Override
        public Object get(Check c, int i) {
            return i == 0 ? c.id : i == 1 ? c.job : i == 3 ? c.photo : (Object) Long.valueOf(c.done ? 1 : 0);
        }
        @Override
        public void set(Check c, int i, Object value) {
            if (i == 0) {
                c.id = (String) value;
            } else if (i == 1) {
                c.job = (String) value;
            } else if (i == 3) {
                c.photo = (String) value;
            } else {
                c.done = ((Number) value).longValue() != 0;
            }
        }
    }

    static class Rules extends SyncRules {
        final List<String> arrived = java.util.Collections.synchronizedList(new ArrayList<String>());

        @Override
        public void fileArrived(String user, String reference, Collection<?> rows) {
            for (Object row : rows) {
                if (!reference.equals(((Check) row).photo)) {
                    throw new IllegalStateException("not a row of " + reference);
                }
            }
            if (rows.isEmpty()) {
                throw new IllegalStateException("no row of " + reference);
            }
            arrived.add(user + " " + reference);
        }
        @Override
        public Collection<String> scopesFor(String user, Session session) {
            return Arrays.asList("tech/" + user);
        }
        @Override
        public Collection<String> scopesOf(Object row, Session session) {
            Job job = row instanceof Job ? (Job) row : session.find(Job.class, ((Check) row).job);
            return job == null || job.tech == null ? new ArrayList<String>() : Arrays.asList("tech/" + job.tech);
        }
        @Override
        public Collection<?> dependentsOf(Object row, Session session) {
            return row instanceof Job ? session.createQuery("SELECT c FROM " + Check.class.getName()
                    + " c WHERE c.job = :job", Check.class).setParameter("job", ((Job) row).id).list()
                    : new ArrayList<Object>();
        }
        @Override
        public String refuse(SyncWrite write, Session session) {
            if (!write.isInsert() && !write.isDelete() && !write.changesOnly("status", "title", "used", "done", "photo")) {
                return "Only the office may do that.";
            }
            return super.refuse(write, session);
        }
    }

    final DataSource pool;
    final EntityManager entities;
    private final File file;

    /// SQLite in a file, so that several connections see one database, or the
    /// server CN1_TX_[engine] names.
    Fixture(String engine) throws IOException {
        String url = System.getenv("CN1_TX_" + engine);
        boolean local = "SQLITE".equals(engine);
        // First: nobody closes what a skipped test left.
        Assumptions.assumeTrue(local || url != null && url.length() > 0, "CN1_TX_" + engine + " is unset");
        file = local ? File.createTempFile("sync", ".db") : null;
        DataSource opened = null;
        boolean whole = false;
        try {
            Models.register(new JobModel());
            Models.register(new CheckModel());
            opened = local ? DataSource.open(file.getPath(), 4) : DataSource.open(url, 4, 5000, 30000);
            entities = EntityManager.open(opened);
            Session s = entities.openSession();
            try {
                empty(s);
            } finally {
                s.close();
            }
            whole = true;
        } finally {
            if (!whole) {
                close(opened, file);
            }
        }
        pool = opened;
    }

    private static void empty(Session s) throws IOException {
        // Those of SyncReferenceTest refer to jobs, and to each other in a circle.
        List<String> tables = new ArrayList<String>(Arrays.asList("sync_note", "sync_contact", "sync_customer",
                "sync_place", "sync_job", "sync_check", SyncLog.CHANGES, SyncLog.SCOPES, SyncLog.APPLIED,
                SyncFiles.FILES, SyncFiles.PARTS, SyncFiles.REFERENCES));
        for (String table : tables) {
            com.codename1.impl.orm.SqlAccess sql = ((SessionImpl) s).sqlAccess();
            if (!sql.describe(table).isEmpty()) {
                drop(sql, table);
            }
        }
        s.createTables();
    }

    /// Drops a table and the foreign keys that refer to it.
    private static void drop(com.codename1.impl.orm.SqlAccess sql, String table) throws IOException {
        String keys = null;
        String more = "";
        if ("mysql".equals(sql.dialect())) {
            keys = "SELECT TABLE_NAME, CONSTRAINT_NAME FROM information_schema.REFERENTIAL_CONSTRAINTS"
                    + " WHERE CONSTRAINT_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME = ?";
        } else if ("sqlserver".equals(sql.dialect())) {
            keys = "SELECT OBJECT_NAME(parent_object_id), name FROM sys.foreign_keys"
                    + " WHERE referenced_object_id = OBJECT_ID(?)";
        } else if ("postgresql".equals(sql.dialect())) {
            more = " CASCADE";
        } else if ("oracle".equals(sql.dialect())) {
            more = " CASCADE CONSTRAINTS";
        }
        if (keys != null) {
            for (Object[] key : sql.query(keys, new Object[] {table}, new int[] {Attribute.TEXT, Attribute.TEXT})) {
                sql.execute("ALTER TABLE " + sql.quote((String) key[0]) + ("mysql".equals(sql.dialect())
                        ? " DROP FOREIGN KEY " : " DROP CONSTRAINT ") + sql.quote((String) key[1]), new Object[0]);
            }
        }
        sql.execute("DROP TABLE " + sql.quote(table) + more, new Object[0]);
    }

    /// Allows each title once. Not every engine has an index over a long text.
    void uniqueTitles() throws IOException {
        Session s = entities.openSession();
        try {
            com.codename1.impl.orm.SqlAccess sql = ((SessionImpl) s).sqlAccess();
            String title = sql.quote("title");
            if ("mysql".equals(sql.dialect())) {
                title += "(100)";
            } else if ("sqlserver".equals(sql.dialect())) {
                sql.execute("ALTER TABLE sync_job ALTER COLUMN title NVARCHAR(200)", new Object[0]);
            } else if ("oracle".equals(sql.dialect())) {
                title = "DBMS_LOB.SUBSTR(" + title + ", 200, 1)";
            }
            sql.execute("CREATE UNIQUE INDEX one_title ON " + sql.quote("sync_job") + " (" + title + ")",
                    new Object[0]);
        } finally {
            s.close();
        }
    }

    interface Work {
        void run(SessionImpl session) throws IOException;
    }

    /// One transaction of the server. Nothing of it is left open when it fails.
    void write(Work work) throws IOException {
        Session s = entities.openSession();
        try {
            s.beginTransaction();
            work.run((SessionImpl) s);
            s.commitTransaction();
        } finally {
            s.close();
        }
    }

    /// Takes a file off the server, as if it had never come.
    int forget(final String ref) throws IOException {
        final int[] gone = new int[1];
        write(s -> {
            com.codename1.impl.orm.SqlAccess sql = s.sqlAccess();
            sql.execute("DELETE FROM " + sql.quote(SyncFiles.PARTS) + " WHERE " + sql.quote("ref") + " = ?",
                    new Object[] {ref});
            gone[0] = sql.execute("DELETE FROM " + sql.quote(SyncFiles.FILES) + " WHERE " + sql.quote("ref")
                    + " = ?", new Object[] {ref});
        });
        return gone[0];
    }

    void close() {
        close(pool, file);
    }

    private static void close(DataSource pool, File file) {
        Models.observeRows(null);
        Models.unregister(Job.class);
        Models.unregister(Check.class);
        if (pool != null) {
            pool.close();
        }
        if (file != null) {
            drop(file);
        }
    }

    /// Deletes a database and what SQLite keeps beside it while it is open.
    static void drop(File database) {
        for (String end : new String[] {"", "-wal", "-shm"}) {
            File file = new File(database.getPath() + end);
            if (file.exists() && !file.delete()) {
                file.deleteOnExit();
            }
        }
    }
}
