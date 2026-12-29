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
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.sync.SyncStore;
import com.codename1.orm.session.Session;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/// Six devices of three technicians and an office work on the same rows while
/// the network loses replies, repeats requests and delivers old ones late, and
/// devices stop in the middle of applying a reply. In the end every device
/// must show exactly the server's rows of its user, and every edit must be
/// found: stored, in a conflict, or refused with a reason.
///
/// [SyncConvergenceTest] runs it on every engine, and BackendSyncTest in
/// vm/tests translates this very source and runs it as a native program.
public final class Convergence {
    private static final String[] USERS = {"ann", "bob", "cid"};

    final Random random;
    final Fixture db;
    final SyncServer server;
    final List<Device> devices = new ArrayList<Device>();
    /// Requests that arrived once and may arrive again.
    final List<Object[]> old = new ArrayList<Object[]>();
    /// Every text a device or the office stored, each used once.
    final Map<String, String> written = new HashMap<String, String>();
    /// Texts the server had at some time, by its own journal.
    final Set<String> stored = new HashSet<String>();
    final Set<String> givenUp = new HashSet<String>();
    /// What devices did to checks, each as [#check], and what the server stored of it.
    final Set<String> checked = new TreeSet<String>();
    final Set<String> storedChecks = new HashSet<String>();
    /// Parts used, by job; those of refused edits are taken off again.
    final Map<String, Long> used = new HashMap<String, Long>();
    int names;

    Convergence(String engine, long seed) throws Exception {
        random = new Random(seed);
        db = new Fixture(engine);
        boolean open = false;
        try {
            server = SyncServer.open(db.entities, new Fixture.Rules());
            final com.codename1.impl.orm.RowObserver log = com.codename1.impl.orm.Models.rowObserver();
            com.codename1.impl.orm.Models.observeRows(new com.codename1.impl.orm.RowObserver() {
                @Override
                public Object beforeCommit(SessionImpl session, List<com.codename1.impl.orm.RowChange> changes)
                        throws java.io.IOException {
                    Object note = log.beforeCommit(session, changes);
                    List<String> texts = new ArrayList<String>();
                    List<String> checks = new ArrayList<String>();
                    for (com.codename1.impl.orm.RowChange change : changes) {
                        if (change.model.type() == Check.class) {
                            if (change.after == null) {
                                checks.add(change.before[0] + GONE);
                            } else {
                                checks.add(change.after[0] + NEW);
                                checks.add(change.after[0] + done(((Number) change.after[2]).longValue() != 0));
                            }
                        } else if (change.after != null) {
                            texts.add((String) change.after[1]);
                            texts.add((String) change.after[2]);
                        }
                    }
                    return new Object[] {note, texts, checks};
                }
                @Override
                @SuppressWarnings("unchecked")
                public void committed(Object note) {
                    stored.addAll((List<String>) ((Object[]) note)[1]);
                    storedChecks.addAll((List<String>) ((Object[]) note)[2]);
                    log.committed(((Object[]) note)[0]);
                }
            });
            for (int i = 0; i < 6; i++) {
                devices.add(new Device(USERS[i % USERS.length]));
            }
            open = true;
        } finally {
            if (!open) {
                close();
            }
        }
    }

    private void close() {
        for (Device device : devices) {
            device.close();
        }
        db.close();
    }

    String text(String who) {
        String text = who + "-" + names++;
        written.put(text, who);
        return text;
    }

    /// Runs one seed, and throws when a copy differs or an edit is lost.
    public static void run(String engine, long seed) throws Exception {
        new Convergence(engine, seed).go();
    }

    void go() throws Exception {
        try {
            for (int i = 0; i < 5; i++) {
                office();
            }
            for (int i = 0; i < 180; i++) {
                int what = random.nextInt(100);
                if (what < 12) {
                    office();
                } else if (what < 60) {
                    edit(devices.get(random.nextInt(devices.size())));
                } else if (what < 97) {
                    sync(devices.get(random.nextInt(devices.size())));
                } else if (what < 99) {
                    repair(devices.get(random.nextInt(devices.size())));
                } else {
                    Thread.sleep(2);
                    server.prune(1);
                    // Weeks have passed, and no network holds a request that long.
                    old.clear();
                }
            }
            finish();
        } finally {
            close();
        }
    }

    private static final String NEW = " new";
    private static final String GONE = " gone";

    private static String done(boolean done) {
        return " done=" + done;
    }

    /// An edit to a check, as the device has it that made it.
    private String check(Device device, String key, String what) {
        return devices.indexOf(device) + "|" + key + what;
    }

    /// What became of an edit to a check is known, or of all of them.
    private void settled(Device device, String key, String what) {
        if (what == null) {
            settled(device, key, NEW);
            settled(device, key, GONE);
            settled(device, key, done(true));
            settled(device, key, done(false));
        } else {
            checked.remove(check(device, key, what));
        }
    }

    void office() throws Exception {
        db.write(s -> office(s));
    }

    private void office(Session s) {
        List<Job> jobs = s.createQuery("SELECT j FROM " + Job.class.getName() + " j ORDER BY j.id", Job.class)
                .list();
        if (jobs.size() < 4 || random.nextInt(5) == 0) {
            Job job = new Job();
            job.id = "o" + names++;
            job.title = text("office");
            job.status = text("office");
            job.tech = USERS[random.nextInt(USERS.length)];
            s.persist(job);
            used.put(job.id, Long.valueOf(0));
        } else {
            Job job = jobs.get(random.nextInt(jobs.size()));
            switch (random.nextInt(4)) {
                case 0:
                    job.tech = USERS[random.nextInt(USERS.length)];
                    break;
                case 1:
                    job.title = text("office");
                    break;
                case 2:
                    job.status = text("office");
                    break;
                default:
                    if (random.nextInt(3) == 0) {
                        for (Check check : s.createQuery("SELECT c FROM " + Check.class.getName()
                                + " c WHERE c.job = :job", Check.class).setParameter("job", job.id).list()) {
                            s.remove(check);
                        }
                        s.remove(job);
                        used.remove(job.id);
                    }
                    break;
            }
        }
    }

    void edit(final Device device) {
        transaction = names;
        toChecks.clear();
        device.edit(new Device.Work() {
            @Override
            public void run(SessionImpl s) {
                int edits = 1 + random.nextInt(3);
                for (int i = 0; i < edits; i++) {
                    one(device, s);
                }
            }
        });
        for (Map.Entry<String, String> edit : toChecks.entrySet()) {
            checked.add(check(device, edit.getKey(), edit.getValue()));
        }
    }

    /// What the running transaction does to checks, all in all.
    private final Map<String, String> toChecks = new HashMap<String, String>();

    void one(Device device, SessionImpl s) {
        List<Job> jobs = s.createQuery("SELECT j FROM " + Job.class.getName() + " j ORDER BY j.id", Job.class)
                .list();
        if (jobs.isEmpty() || random.nextInt(12) == 0) {
            Job job = new Job();
            job.id = "d" + names++;
            job.title = text(device.user);
            job.status = text(device.user);
            job.tech = device.user;
            s.persist(job);
            used.put(job.id, Long.valueOf(0));
            return;
        }
        Job job = jobs.get(random.nextInt(jobs.size()));
        switch (random.nextInt(6)) {
            case 0:
                job.title = replace(job.title, text(device.user));
                break;
            case 1:
                job.status = replace(job.status, text(device.user));
                break;
            case 2:
                int parts = 1 + random.nextInt(3);
                job.used += parts;
                add(job.id, parts);
                break;
            case 3:
                s.flush();
                s.increment(Job.class, job.id, "used", 1);
                s.refresh(job);
                add(job.id, 1);
                break;
            case 4:
                Check check = new Check();
                check.id = "c" + names++;
                check.job = job.id;
                s.persist(check);
                toChecks.put(check.id, NEW);
                break;
            default:
                List<Check> checks = s.createQuery("SELECT c FROM " + Check.class.getName() + " c ORDER BY c.id",
                        Check.class).list();
                if (!checks.isEmpty()) {
                    Check some = checks.get(random.nextInt(checks.size()));
                    String before = toChecks.get(some.id);
                    if (random.nextInt(4) == 0) {
                        s.remove(some);
                        if (NEW.equals(before)) {
                            toChecks.remove(some.id);
                        } else {
                            toChecks.put(some.id, GONE);
                        }
                    } else {
                        some.done = !some.done;
                        if (before == null) {
                            toChecks.put(some.id, done(some.done));
                        } else if (!NEW.equals(before)) {
                            // Twice is not at all.
                            toChecks.remove(some.id);
                        }
                    }
                }
                break;
        }
    }

    /// A text written over in its own transaction was never anybody's to see.
    String replace(String before, String after) {
        if (names(before) >= transaction) {
            givenUp.add(before);
        }
        return after;
    }

    /// The first name given out in the running transaction.
    int transaction;

    private static int names(String text) {
        return Integer.parseInt(text.substring(text.indexOf('-') + 1));
    }

    void add(String job, long parts) {
        Long before = used.get(job);
        if (before != null) {
            used.put(job, Long.valueOf(before.longValue() + parts));
        }
    }

    void sync(Device device) throws Exception {
        Map<?, ?> request = device.request(1 + random.nextInt(4), 1 + random.nextInt(8));
        int fate = random.nextInt(10);
        if (fate == 0) {
            // Lost on the way there.
            return;
        }
        Map<?, ?> answer = Device.send(server, device.user, request);
        old.add(new Object[] {device.user, request});
        if (fate == 1) {
            // Lost on the way back.
            return;
        }
        if (fate == 2) {
            answer = Device.send(server, device.user, request);
        }
        if (fate == 3) {
            Object[] late = old.get(random.nextInt(old.size()));
            Device.send(server, (String) late[0], (Map<?, ?>) late[1]);
        }
        if (fate == 4) {
            // The user goes on working while the reply is on its way.
            edit(device);
        }
        device.apply(answer, 1 + random.nextInt(4), fate == 5 ? random.nextInt(4) : Integer.MAX_VALUE);
    }

    void repair(Device device) throws Exception {
        for (final SyncStore.Tx tx : device.store(store -> store.refused())) {
            forget(device, tx);
            for (SyncStore.Edit edit : tx.edits) {
                if (edit.was == null) {
                    // What followed goes with the row it was made to.
                    String queued = device.queued(edit.key);
                    for (String text : written.keySet()) {
                        if (queued.contains(":" + text + "4:") || queued.contains(":" + text + " ")
                                || queued.contains(":" + text + "6:")) {
                            givenUp.add(text);
                        }
                    }
                }
            }
            device.store(store -> {
                store.discard(tx.id);
                return null;
            });
        }
    }

    void forget(Device device, SyncStore.Tx tx) {
        for (SyncStore.Edit edit : tx.edits) {
            assertTrue(tx.reason != null && tx.reason.length() > 0, "refused without a reason");
            if (edit.model.type() == Check.class) {
                // Later edits go with a row that was never made.
                settled(device, edit.key, edit.was == null ? null : edit.now == null ? GONE
                        : done("1".equals(edit.now.get("done"))));
                continue;
            }
            if (edit.now == null) {
                continue;
            }
            givenUp.add(edit.now.get("title"));
            givenUp.add(edit.now.get("status"));
            if (edit.now.get("used") != null) {
                add(edit.key, -(Long.parseLong(edit.now.get("used"))
                        - (edit.was == null ? 0 : Long.parseLong(edit.was.get("used")))));
            }
            if (edit.was == null) {
                used.remove(edit.key);
            }
        }
    }

    void finish() throws Exception {
        // What waited behind a refused edit may be refused in its turn.
        boolean refused = true;
        for (int round = 0; round < 200 && refused; round++) {
            refused = false;
            for (Device device : devices) {
                device.settle(server);
                refused |= !device.store(store -> store.refused()).isEmpty();
                repair(device);
            }
        }
        for (Device device : devices) {
            device.settle(server);
        }
        Set<String> lost = new HashSet<String>(written.keySet());
        lost.removeAll(stored);
        lost.removeAll(givenUp);
        for (Device device : devices) {
            assertEquals(0, device.store(store -> store.pending()).intValue(), "edits left on " + device.user);
            assertEquals(0, device.store(store -> store.refused()).size());
            for (SyncStore.Conflict conflict : device.store(store -> store.conflicts())) {
                if (conflict.model.type() == Check.class) {
                    if ("changed".equals(conflict.kind)) {
                        settled(device, conflict.key, GONE);
                    } else {
                        settled(device, conflict.key, done(true));
                        settled(device, conflict.key, done(false));
                    }
                    continue;
                }
                lost.remove(conflict.device);
                if (conflict.row != null) {
                    lost.removeAll(conflict.row.values());
                }
            }
        }
        assertTrue(lost.isEmpty(), "edits nobody can find: " + new TreeSet<String>(lost));
        for (String edit : new ArrayList<String>(checked)) {
            if (storedChecks.contains(edit.substring(edit.indexOf('|') + 1))) {
                checked.remove(edit);
            }
        }
        assertTrue(checked.isEmpty(), "edits to checks nobody can find: " + checked);

        List<Job> jobs;
        List<Check> checks;
        Session s = db.entities.openSession();
        try {
            jobs = s.createQuery("SELECT j FROM " + Job.class.getName() + " j ORDER BY j.id", Job.class).list();
            checks = s.createQuery("SELECT c FROM " + Check.class.getName() + " c ORDER BY c.id", Check.class)
                    .list();
        } finally {
            s.close();
        }
        Map<String, String> techs = new HashMap<String, String>();
        for (Job job : jobs) {
            techs.put(job.id, job.tech);
            assertEquals(used.get(job.id), Long.valueOf(job.used), "parts used on " + job.id);
        }
        for (Device device : devices) {
            List<String> expected = new ArrayList<String>();
            for (Job job : jobs) {
                if (device.user.equals(job.tech)) {
                    expected.add(show(job));
                }
            }
            for (Check check : checks) {
                if (device.user.equals(techs.get(check.job))) {
                    expected.add(check.id + " " + check.job + " " + check.done);
                }
            }
            List<String> shown = new ArrayList<String>();
            for (Job job : device.all(Job.class)) {
                shown.add(show(job));
            }
            for (Check check : device.all(Check.class)) {
                shown.add(check.id + " " + check.job + " " + check.done);
            }
            assertEquals(expected, shown, "what " + device.user + " sees");
        }
    }

    private static String show(Job job) {
        return job.id + " " + job.title + " " + job.status + " " + job.tech + " " + job.used;
    }
}
