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
package com.codename1.backend.orm;

import com.codename1.backend.Database;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Relationship;
import com.codename1.orm.session.Session;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// A query returning N owners of an eager element collection loads that
/// collection in one statement, not one per owner. BuildCloud's build list
/// paid two queries per build for its two collections, each a round trip to a
/// remote database.
class ElementCollectionBatchTest {
    static class Owner implements com.codename1.impl.orm.ManagedEntity {
        com.codename1.impl.orm.EntityState state;
        public com.codename1.impl.orm.EntityState __cn1OrmState() { return state; }
        public void __cn1OrmState(com.codename1.impl.orm.EntityState value) { state = value; }
        long id;
        String name;
        List<String> tags;
        List<String> notes;
    }

    static class OwnerModel extends EntityModel<Owner> {
        private final Attribute[] attrs = {
            new Attribute("id", "id", Attribute.BIGINT, true, false, false, false),
            new Attribute("name", "name", Attribute.TEXT, false, false, true, false)
        };
        private final Relationship[] relations = {
            new Relationship("tags", String.class, true, false, -1, "", "owner_tags", "owner_id", "tag", 0, false,
                    false, "", "position", "", true),
            new Relationship("notes", String.class, true, false, -1, "", "owner_notes", "owner_id", "note", 0, false,
                    false, "", "position", "", true)
        };
        public Class<Owner> type() { return Owner.class; }
        public String table() { return "batch_owner"; }
        public Attribute[] attributes() { return attrs; }
        public Relationship[] relationships() { return relations; }
        public Owner create() { return new Owner(); }
        public Object get(Owner o, int i) { return i == 0 ? (Object) Long.valueOf(o.id) : o.name; }
        public void set(Owner o, int i, Object value) {
            if (i == 0) o.id = ((Number) value).longValue(); else o.name = (String) value;
        }
        public Object relation(Owner o, int i) { return i == 0 ? o.tags : o.notes; }
        @SuppressWarnings("unchecked")
        public void relation(Owner o, int i, Object value) {
            if (i == 0) o.tags = (List<String>) value; else o.notes = (List<String>) value;
        }
    }

    static class Named implements com.codename1.impl.orm.ManagedEntity {
        com.codename1.impl.orm.EntityState state;
        public com.codename1.impl.orm.EntityState __cn1OrmState() { return state; }
        public void __cn1OrmState(com.codename1.impl.orm.EntityState value) { state = value; }
        String id;
        List<String> tags;
    }

    static class NamedModel extends EntityModel<Named> {
        private final Attribute[] attrs = {new Attribute("id", "id", Attribute.TEXT, true, false, false, false)};
        private final Relationship[] relations = {
            new Relationship("tags", String.class, true, false, -1, "", "named_tags", "owner_id", "tag", 0, false,
                    false, "", "position", "", true)
        };
        public Class<Named> type() { return Named.class; }
        public String table() { return "batch_named"; }
        public Attribute[] attributes() { return attrs; }
        public Relationship[] relationships() { return relations; }
        public Named create() { return new Named(); }
        public Object get(Named o, int i) { return o.id; }
        public void set(Named o, int i, Object value) { o.id = (String) value; }
        public Object relation(Named o, int i) { return o.tags; }
        @SuppressWarnings("unchecked")
        public void relation(Named o, int i, Object value) { o.tags = (List<String>) value; }
    }

    private final List<String> queries = new ArrayList<String>();

    @Test
    void eagerElementCollectionsLoadOnceForAllOwners() throws Exception {
        Database db = Database.open(":memory:");
        try {
            Session session = session(db);
            session.createTables();
            for (int id = 1; id <= 12; id++) {
                db.execute("INSERT INTO batch_owner (id, name) VALUES (?, ?)", new Object[] {id, "o" + id});
                if (id == 7) continue; // an owner with no elements at all
                // Written out of position order: the load must restore it.
                for (int p = 2; p >= 0; p--) {
                    db.execute("INSERT INTO owner_tags (owner_id, position, tag) VALUES (?, ?, ?)",
                            new Object[] {id, p, "t" + id + "-" + p});
                }
                db.execute("INSERT INTO owner_notes (owner_id, position, note) VALUES (?, 0, ?)",
                        new Object[] {id, "n" + id});
            }
            queries.clear();
            List<Owner> owners = session.query(Owner.class).list();
            assertEquals(12, owners.size());
            // One for the owners, one per collection; was 1 + 2 * 12.
            assertEquals(3, queries.size(), queries.toString());
            for (Owner o : owners) {
                if (o.id == 7) {
                    assertEquals(new ArrayList<String>(), new ArrayList<String>(o.tags));
                    assertEquals(new ArrayList<String>(), new ArrayList<String>(o.notes));
                    continue;
                }
                assertEquals(Arrays.asList("t" + o.id + "-0", "t" + o.id + "-1", "t" + o.id + "-2"),
                        new ArrayList<String>(o.tags));
                assertEquals(Arrays.asList("n" + o.id), new ArrayList<String>(o.notes));
            }
            // The batched collections are tracked like individually loaded
            // ones: an unchanged flush writes nothing, a change is saved.
            session.beginTransaction();
            Owner first = owners.get(0);
            first.tags.add("added");
            session.commitTransaction();
            session.clear();
            Owner again = session.find(Owner.class, Long.valueOf(first.id));
            assertEquals(Arrays.asList("t1-0", "t1-1", "t1-2", "added"), new ArrayList<String>(again.tags));
            assertEquals(Arrays.asList("t2-0", "t2-1", "t2-2"),
                    new ArrayList<String>(session.find(Owner.class, Long.valueOf(2)).tags));
            session.close();
        } finally {
            db.close();
        }
    }

    @Test
    void aSingleOwnerStillLoadsItsCollection() throws Exception {
        Database db = Database.open(":memory:");
        try {
            Session session = session(db);
            session.createTables();
            db.execute("INSERT INTO batch_owner (id, name) VALUES (1, 'one')", new Object[0]);
            db.execute("INSERT INTO owner_tags (owner_id, position, tag) VALUES (1, 0, 'a'), (1, 1, 'b')",
                    new Object[0]);
            List<Owner> owners = session.query(Owner.class).list();
            assertEquals(Arrays.asList("a", "b"), new ArrayList<String>(owners.get(0).tags));
            assertEquals(new ArrayList<String>(), new ArrayList<String>(owners.get(0).notes));
            session.close();
        } finally {
            db.close();
        }
    }

    /// A database that matches owner keys the Java side cannot (here a
    /// NOCASE column holding the key in another case) must not lose rows:
    /// the chunk falls back to loading owner by owner.
    @Test
    void keysTheDatabaseMatchesDifferentlyFallBackInsteadOfDroppingRows() throws Exception {
        Database db = Database.open(":memory:");
        try {
            Session session = session(db);
            session.createTables();
            db.execute("DROP TABLE named_tags", new Object[0]);
            db.execute("CREATE TABLE named_tags (owner_id TEXT COLLATE NOCASE NOT NULL, position INTEGER NOT NULL, "
                    + "tag TEXT, PRIMARY KEY(owner_id, position))", new Object[0]);
            db.execute("INSERT INTO batch_named (id) VALUES ('alpha'), ('beta')", new Object[0]);
            db.execute("INSERT INTO named_tags (owner_id, position, tag) VALUES ('ALPHA', 0, 'a0'), ('alpha', 1, 'a1'), "
                    + "('beta', 0, 'b0')", new Object[0]);
            List<Named> named = session.query(Named.class).list();
            assertEquals(2, named.size());
            for (Named n : named) {
                if ("alpha".equals(n.id)) {
                    assertEquals(Arrays.asList("a0", "a1"), new ArrayList<String>(n.tags));
                } else {
                    assertEquals(Arrays.asList("b0"), new ArrayList<String>(n.tags));
                }
            }
            session.close();
        } finally {
            db.close();
        }
    }

    private Session session(Database db) {
        com.codename1.impl.orm.BackendSqlAccess adapter =
                new com.codename1.impl.orm.BackendSqlAccess(null, db, com.codename1.db.sql.Dialect.SQLITE);
        com.codename1.impl.orm.SqlAccess access = (com.codename1.impl.orm.SqlAccess) java.lang.reflect.Proxy
                .newProxyInstance(getClass().getClassLoader(), new Class[] {com.codename1.impl.orm.SqlAccess.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("query")) queries.add((String) args[0]);
                            if (method.getName().equals("close")) return null;
                            try {
                                return method.invoke(adapter, args);
                            } catch (java.lang.reflect.InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
        Map<String, EntityModel<?>> models = new LinkedHashMap<String, EntityModel<?>>();
        models.put(Owner.class.getName(), new OwnerModel());
        models.put(Named.class.getName(), new NamedModel());
        return new com.codename1.impl.orm.SessionImpl(access, models);
    }
}
