/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline.field;

import com.codename1.appkit.Net;
import com.codename1.db.Database;
import com.codename1.io.Log;
import com.codename1.io.Preferences;
import com.codename1.io.Util;
import com.codename1.mapping.Mappers;
import com.codename1.orm.EntityManager;
import com.codename1.orm.session.Session;
import com.codename1.orm.sync.EntitySync;
import com.codename1.orm.sync.EntitySyncListener;
import com.codename1.security.Hash;
import com.codename1.ui.CN;
import com.codename1.util.Base64;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.ClockDto;
import com.codenameone.examples.fieldline.api.DiagnosisDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.PhotoDto;
import com.codenameone.examples.fieldline.api.PhotoUploadDto;
import com.codenameone.examples.fieldline.api.SignatureDto;
import com.codenameone.examples.fieldline.api.StatusDto;
import com.codenameone.examples.fieldline.api.TechnicianDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.domain.ClockRules;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codenameone.examples.fieldline.domain.JobPhoto;
import com.codenameone.examples.fieldline.domain.Signature;
import com.codenameone.examples.fieldline.domain.Site;
import com.codenameone.examples.fieldline.domain.TimeClock;
import com.codenameone.examples.fieldline.domain.TimeEntry;
import com.codenameone.examples.fieldline.domain.Work;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Api;
import com.codenameone.examples.fieldline.ui.Nav;
import com.codenameone.examples.fieldline.ui.Ui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The technician's work, on the phone.
///
/// Basements, lift shafts and plant rooms have no signal, so the screens read
/// and write a copy of the technician's jobs in a database on the phone, one
/// for each account. [EntitySync] sends what was done as soon as there is a
/// network and brings what the office changed. The rules are the server's own,
/// [Work] and [TimeClock], so the phone refuses what the server would.
///
/// The calls are those of the REST contract, and are passed on to it where
/// there is no copy: before the first sync, on a server that has no sync, and
/// for a dispatcher looking at somebody else's job.
public final class FieldWork {
    /// How many pictures of a job are read, which is as many as are shown.
    static final int PICTURES = 6;
    private static final String NOBODY = "Could not reach the server. Check your connection.";
    private static final int HORIZON_DAYS = 7;
    private static final String COPIED = "fieldline.work.copied.";
    private static final String ME = "fieldline.work.me.";
    private static final String DAY = "fieldline.work.day.";
    /// The copies to delete once they are settled, a database and its account on
    /// each line: the app may be closed before that. No account means that the copy
    /// goes whatever is in it.
    private static final String LEFT = "fieldline.work.left";
    /// How often the server is asked who the technician is.
    private static final long REFRESH = 3600000L;
    /// How soon again when it did not answer.
    private static final long AGAIN = 60000L;

    /// The open databases, by account. One stays open when its account signs
    /// out while a sync is under way.
    private static final Map<String, FieldWork> OPENED = new HashMap<String, FieldWork>();
    /// The signed-in technician's, or null.
    private static FieldWork current;
    private static boolean offline;
    /// The last sync there was when the app started without a server, or null.
    private static Date before;

    private final String name;
    private final String username;
    private final String techId;
    private final EntityManager entities;
    private final EntitySync sync;
    /// The server has no sync: an edition or a version without it.
    private boolean unsupported;
    /// The account signed out, so the copy goes if the server has all of it once
    /// what is under way is over.
    private boolean leaving;
    /// The account is closed, so the copy goes whatever is in it.
    private boolean forgotten;
    /// Somebody of that name signed in before it was gone, and gets a new one.
    private boolean again;
    private long refreshed;
    /// When the day the screens last showed began.
    private long date;
    /// The pictures a screen asked for before they were here.
    private final Set<String> awaited = new HashSet<String>();

    private interface Task<T> {
        T run(Session session) throws IOException;
    }

    /// Something the rules do not allow, in words for the user.
    private static final class Refusal extends IOException {
        Refusal(String why) {
            super(why);
        }
    }

    // ------------------------------------------------------- the lifecycle

    private FieldWork(String name, String username, String techId) throws IOException {
        this.name = name;
        this.username = username;
        this.techId = techId;
        date = dayBegins(System.currentTimeMillis(), daysBeginLater());
        entities = EntityManager.open(name);
        boolean opened = false;
        try {
            Session session = entities.openSession();
            try {
                session.createTables();
            } finally {
                session.close();
            }
            sync = EntitySync.open(entities, base() + "/api/sync", username);
            opened = true;
        } finally {
            if (!opened) {
                entities.close();
            }
        }
        sync.files().setDownloadAll(isCopied());
        sync.addListener(new EntitySyncListener() {
            @Override
            public void rowsChanged(List<Class<?>> changed) {
                // Not before the first copy is whole: the screens wait for that.
                if (current == FieldWork.this && isReady()) {
                    LiveChannel.workChanged();
                }
            }

            @Override
            public void statusChanged(EntitySync source) {
                if (current != FieldWork.this) {
                    // Signed out while this was under way. Not from in here: the
                    // sync still has the database open.
                    CN.callSerially(FieldWork.this::left);
                    return;
                }
                if (offline && source.getLastSync() != null && !source.getLastSync().equals(before)) {
                    offline = false;
                    Nav.reconnected();
                }
                // A phone that lies on the seat all night shows the new day in the
                // morning. It is asked once a minute, without a network as well.
                long now = dayBegins(System.currentTimeMillis(), daysBeginLater());
                boolean next = now != date;
                date = now;
                if (hasAwaited() || next && isReady()) {
                    LiveChannel.workChanged();
                }
            }
        });
    }

    private static String base() {
        return com.codenameone.examples.fieldline.net.Session.serverUrl();
    }

    static String databaseOf(UserDto user) {
        return databaseOf(com.codenameone.examples.fieldline.net.Session.owner(user.username()));
    }

    private static String databaseOf(String owner) {
        try {
            return "fieldline-" + Hash.toHex(Hash.sha256(owner.getBytes("UTF-8"))).substring(0, 16);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible.toString());
        }
    }

    /// Opens the signed-in account's copy and keeps it in step from here on.
    public static void start() {
        UserDto user = com.codenameone.examples.fieldline.net.Session.user();
        if (user == null || !user.technician() || user.techId() == null || user.techId().length() == 0) {
            // Who is no technician any more has a copy here from when they were.
            signedOut(user);
            return;
        }
        String name = databaseOf(user);
        FieldWork work = OPENED.get(name);
        if (work != null && work.forgotten) {
            // Its last request is still under way. The server answers until then.
            signedOut();
            work.again = true;
            return;
        }
        if (work == null && "".equals(remembered().get(name))) {
            // It was to go whatever is in it, and is not this account's day.
            delete(name);
            if (remembered().containsKey(name)) {
                signedOut();
                return;
            }
        }
        if (work == null) {
            try {
                work = new FieldWork(name, user.username(), user.techId());
            } catch (IOException noDatabase) {
                Log.e(noDatabase);
            } catch (RuntimeException noDatabase) {
                Log.e(noDatabase);
            }
            if (work == null) {
                // The app then works as long as there is a network.
                signedOut();
                return;
            }
            OPENED.put(name, work);
        }
        if (current != work) {
            signedOut();
            current = work;
        }
        work.leaving = false;
        remember(name, null);
        if (!work.unsupported) {
            work.sync.start();
        }
    }

    /// Stops syncing. The copy stays for the next [#start].
    public static void stop() {
        stop(false);
    }

    /// Stops syncing, as nobody is signed in any more. The copy has customers'
    /// addresses and signatures in it, so it goes as well, unless there is
    /// something in it that the server does not have.
    public static void signedOut() {
        stop(true);
    }

    /// The same when the session turns out to have ended before the app opened
    /// the copy: `last` is who was signed in, or null.
    public static void signedOut(UserDto last) {
        if (current != null || last == null) {
            signedOut();
            return;
        }
        leave(databaseOf(last), last.username());
    }

    /// Goes on with what a sign-out left when the app was closed before the server
    /// had everything of a copy, or before it was deleted.
    public static void resume() {
        for (Map.Entry<String, String> copy : remembered().entrySet()) {
            if (copy.getValue().length() == 0) {
                if (!OPENED.containsKey(copy.getKey())) {
                    delete(copy.getKey());
                }
            } else if (current == null || !current.name.equals(copy.getKey())) {
                leave(copy.getKey(), copy.getValue());
            }
        }
    }

    private static void leave(String name, String username) {
        try {
            FieldWork work = OPENED.get(name);
            if (work != null && work.forgotten) {
                // Noted as one to delete whatever is in it, which has to stay so.
                work.left();
                return;
            }
            if (work == null) {
                if (!Database.exists(name)) {
                    remember(name, null);
                    return;
                }
                work = new FieldWork(name, username, "");
                OPENED.put(name, work);
            }
            work.leaving = true;
            remember(name, username);
            work.left();
        } catch (IOException broken) {
            Log.e(broken);
        } catch (RuntimeException broken) {
            Log.e(broken);
        }
    }

    private static Map<String, String> remembered() {
        Map<String, String> out = new HashMap<String, String>();
        for (String line : Util.split(Preferences.get(LEFT, ""), "\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) {
                out.put(line.substring(0, tab), line.substring(tab + 1));
            }
        }
        return out;
    }

    /// Notes that a copy is to go, or with no `username` that it is dealt with.
    private static void remember(String name, String username) {
        Map<String, String> copies = remembered();
        if (username == null ? copies.remove(name) == null : username.equals(copies.put(name, username))) {
            return;
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> copy : copies.entrySet()) {
            out.append(copy.getKey()).append('\t').append(copy.getValue()).append('\n');
        }
        Preferences.set(LEFT, out.toString());
    }

    private static void stop(boolean leaving) {
        final FieldWork work = current;
        current = null;
        offline = false;
        for (FieldWork each : OPENED.values()) {
            each.again = false;
        }
        if (work == null) {
            return;
        }
        work.leaving = leaving;
        if (leaving && !work.forgotten) {
            remember(work.name, work.username);
        }
        work.sync.stop();
        work.left();
    }

    /// Closes a database whose account is not the current one any more, once
    /// nothing is on its way to or from it.
    private void left() {
        if (current == this || sync.isSyncing() || OPENED.get(name) != this) {
            return;
        }
        boolean settled = forgotten || leaving && isSettled(sync);
        close();
        if (settled) {
            delete(name);
        } else {
            // With something unsent in it, it waits for its account to sign in again.
            remember(name, null);
        }
        if (again) {
            start();
        }
    }

    private void close() {
        OPENED.remove(name);
        try {
            entities.close();
        } catch (IOException failed) {
            Log.e(failed);
        }
    }

    /// Whether a copy that is to go waits for the last request made with it.
    public static boolean isForgetting() {
        for (FieldWork each : OPENED.values()) {
            if (each.forgotten) {
                return true;
            }
        }
        return false;
    }

    /// Deletes the copy of the account `owner` from this phone, which was closed.
    /// See [com.codenameone.examples.fieldline.net.Session#owner(String)].
    public static void forget(String owner) {
        if (owner == null) {
            stop();
            return;
        }
        // Not only the open one: the copy of somebody who is no technician any
        // more is still here if it had something unsent in it.
        String name = databaseOf(owner);
        FieldWork work = OPENED.get(name);
        if (work == null) {
            delete(name);
            return;
        }
        // Not from under a request that is still on its way: its answer is written
        // to the database, which goes after that. Nobody finds it here any more.
        work.forgotten = true;
        forgetCopied(name);
        remember(name, "");
        if (current == work) {
            stop();
        }
        work.left();
    }

    private static void forgetCopied(String name) {
        Preferences.delete(COPIED + name);
        Preferences.delete(ME + name);
        Preferences.delete(DAY + name);
    }

    private static void delete(String name) {
        // Noted until it is gone: what could not be deleted is tried again by [#resume()].
        remember(name, "");
        forgetCopied(name);
        try {
            if (Database.exists(name)) {
                Database.delete(name);
            }
            remember(name, null);
        } catch (IOException failed) {
            Log.e(failed);
        }
    }

    /// Whether a picture that was asked for has come.
    private boolean hasAwaited() {
        boolean out = false;
        try {
            for (String reference : new ArrayList<String>(awaited)) {
                if (sync.files().isHere(reference)) {
                    awaited.remove(reference);
                    out = true;
                }
            }
        } catch (IOException failed) {
            Log.e(failed);
        }
        return out;
    }

    /// Whether this phone has a copy of `user`'s work to go on with.
    public static boolean hasCopy(UserDto user) {
        return user != null && user.technician() && Preferences.get(COPIED + databaseOf(user), false)
                && Preferences.get(ME + databaseOf(user), null) != null;
    }

    /// The app started without a server; [Nav#reconnected] runs once there is one.
    public static void startedOffline() {
        offline = true;
        before = current == null ? null : current.sync.getLastSync();
    }

    /// The signed-in technician's sync, or null.
    public static EntitySync sync() {
        return current == null || current.unsupported ? null : current.sync;
    }

    /// Whether the screens show the copy on this phone.
    public static boolean isLocal() {
        return current != null && current.isReady();
    }

    /// Whether that goes for this job, which may be somebody else's.
    static boolean isLocal(String jobId) {
        return isLocal() && current.isMine(jobId);
    }

    /// Whether the server could not be reached when it was last asked.
    public static boolean isOffline() {
        EntitySync sync = sync();
        return sync != null && sync.getError() != null && sync.getErrorCode() == 0;
    }

    /// How many changes the server has not confirmed.
    public static int pending() {
        EntitySync sync = sync();
        try {
            return sync == null ? 0 : sync.getPendingCount() + sync.files().getPendingCount();
        } catch (IOException failed) {
            Log.e(failed);
            return 0;
        }
    }

    /// How many changes and pictures the server turned down. They are not among
    /// the [#pending()].
    public static int refused() {
        EntitySync sync = sync();
        try {
            return sync == null ? 0 : sync.getRefused().size() + sync.files().getRefused().size();
        } catch (IOException failed) {
            Log.e(failed);
            return 0;
        }
    }

    /// Whether the server has everything that was done here. Not when that cannot
    /// be told.
    public static boolean isAllSent() {
        EntitySync sync = sync();
        try {
            return sync == null || sync.getPendingCount() == 0 && sync.files().getPendingCount() == 0
                    && sync.getRefused().isEmpty() && sync.files().getRefused().isEmpty();
        } catch (IOException failed) {
            Log.e(failed);
            return false;
        }
    }

    /// How many changes met one of the office's.
    public static int conflicts() {
        EntitySync sync = sync();
        try {
            return sync == null ? 0 : sync.getConflicts().size();
        } catch (IOException failed) {
            Log.e(failed);
            return 0;
        }
    }

    /// Whether the copy has nothing in it that would be missed: everything is sent,
    /// and no value that gave way to one of the office's is waiting to be looked at.
    /// Signing out deletes it then.
    public static boolean isSettled() {
        EntitySync sync = sync();
        return sync == null || isSettled(sync);
    }

    private static boolean isSettled(EntitySync sync) {
        try {
            return sync.getPendingCount() == 0 && sync.files().getPendingCount() == 0
                    && sync.files().getRefused().isEmpty() && sync.getRefused().isEmpty() && sync.getConflicts().isEmpty();
        } catch (IOException failed) {
            Log.e(failed);
            return false;
        }
    }

    /// The server has news for this technician.
    public static void nudge() {
        EntitySync sync = sync();
        if (sync != null) {
            sync.syncNow();
        }
    }

    /// Runs `then` once everything done here has been sent, or could not be, or
    /// after `patience` milliseconds: what the server is about to work with should
    /// be what is on the screen, but photos can take minutes. Not once the session
    /// it was asked in has ended.
    public static void afterSending(int patience, Runnable then) {
        if (!isLocal() || pending() == 0) {
            then.run();
            return;
        }
        Sending sending = new Sending(current, then);
        current.sync.addListener(sending);
        CN.setTimeout(patience, sending);
        current.sync.syncNow();
    }

    /// Waits for what is on its way out, and for no more than that.
    private static final class Sending implements EntitySyncListener, Runnable {
        private final FieldWork asked;
        private final Runnable then;
        private final int session = com.codenameone.examples.fieldline.net.Session.number();
        private boolean told;

        Sending(FieldWork asked, Runnable then) {
            this.asked = asked;
            this.then = then;
        }

        @Override
        public void rowsChanged(List<Class<?>> changed) {
        }

        @Override
        public void statusChanged(EntitySync source) {
            // Not when the sync is over: the pictures of three months may come in
            // after what was done here has gone out.
            if (current != asked || !source.isSyncing() || pending() == 0) {
                run();
            }
        }

        @Override
        public void run() {
            if (told) {
                return;
            }
            told = true;
            asked.sync.removeListener(this);
            // Not from in here: it may sign out, and close the database.
            CN.callSerially(() -> {
                if (session == com.codenameone.examples.fieldline.net.Session.number()) {
                    then.run();
                }
            });
        }
    }

    private boolean isCopied() {
        return Preferences.get(COPIED + name, false);
    }

    private boolean isReady() {
        return !unsupported && isCopied() && Preferences.get(ME + name, null) != null;
    }

    // --------------------------------------------------- local, or a request

    /// Runs one of the two, after the first sync if there has been none.
    private static void choose(final Runnable local, final Runnable remote) {
        final FieldWork work = current;
        if (work == null || work.unsupported) {
            remote.run();
        } else if (work.isCopied()) {
            (work.isReady() ? local : remote).run();
        } else {
            final int session = com.codenameone.examples.fieldline.net.Session.number();
            work.sync.syncNow(done -> {
                if (current != work) {
                    // Nobody waits for it after signing out. Who is no technician
                    // any more is still signed in.
                    if (session == com.codenameone.examples.fieldline.net.Session.number()) {
                        remote.run();
                    }
                    return;
                }
                if (done.booleanValue()) {
                    Preferences.set(COPIED + work.name, true);
                    // Not before: the first screen should not wait for pictures.
                    work.sync.files().setDownloadAll(true);
                } else if (work.sync.getErrorCode() == 404 || work.sync.getErrorCode() == 405) {
                    work.unsupported = true;
                    work.sync.stop();
                }
                (work.isReady() ? local : remote).run();
            });
        }
    }

    /// The same for a call about one job, which may be somebody else's.
    private static void choose(final String jobId, final Runnable local, final Runnable remote) {
        choose(() -> (current.isMine(jobId) ? local : remote).run(), remote);
    }

    private boolean isMine(String jobId) {
        Session session = entities.openSession();
        try {
            Job job = session.find(Job.class, jobId);
            return job != null && techId.equals(job.getTechId());
        } catch (RuntimeException broken) {
            // The call itself will say so.
            Log.e(broken);
            return true;
        } finally {
            session.close();
        }
    }

    private static <T> void local(Net.Ok<T> ok, Net.Failed failed, Task<T> task) {
        local(ok, failed, "This phone could not store that.", task);
    }

    private static <T> void read(Net.Ok<T> ok, Net.Failed failed, Task<T> task) {
        local(ok, failed, "This phone's copy could not be read.", task);
    }

    private static <T> void local(Net.Ok<T> ok, Net.Failed failed, String trouble, Task<T> task) {
        T out;
        Session session = current.entities.openSession();
        try {
            session.beginTransaction();
            out = task.run(session);
            session.commitTransaction();
        } catch (Refusal refused) {
            session.rollbackTransaction();
            failed.failed(409, refused.getMessage());
            return;
        } catch (IOException broken) {
            broken(session, broken, trouble, failed);
            return;
        } catch (RuntimeException broken) {
            broken(session, broken, trouble, failed);
            return;
        } finally {
            session.close();
        }
        ok.got(out);
    }

    private static void broken(Session session, Exception why, String trouble, Net.Failed failed) {
        Log.e(why);
        if (session.isTransactionActive()) {
            session.rollbackTransaction();
        }
        failed.failed(0, trouble);
    }

    private static void allow(String refusal) throws IOException {
        if (refusal != null) {
            throw new Refusal(refusal);
        }
    }

    // ------------------------------------------------------------- the day

    public static void today(final Net.Ok<TodayDto> ok, final Net.Failed failed) {
        choose(() -> {
            read(ok, failed, session -> current.day(session));
            current.refresh();
        }, () -> {
            final FieldWork asked = current;
            Api.field().today(Net.to(day -> {
                if (!isDay(day)) {
                    failed.failed(0, NOBODY);
                    return;
                }
                if (asked != null && asked == current) {
                    asked.remember(day);
                }
                ok.got(day);
            }, failed));
        });
    }

    /// Who the technician is does not travel with the jobs, nor does when a day
    /// begins where the company is. Returns whether it is news.
    private boolean remember(TodayDto day) {
        refreshed = System.currentTimeMillis();
        String me = Mappers.toJson(day.me());
        boolean news = !me.equals(Preferences.get(ME + name, null)) || day.day() != Preferences.get(DAY + name, 0L);
        Preferences.set(ME + name, me);
        Preferences.set(DAY + name, day.day());
        return news;
    }

    /// Asks for the same again now and then, behind what is on the screen.
    private void refresh() {
        long ago = System.currentTimeMillis() - refreshed;
        // Less than nothing when the clock was set back since.
        if (isOffline() || ago >= 0 && ago < REFRESH) {
            return;
        }
        refreshed = System.currentTimeMillis();
        final Runnable again = () -> refreshed = System.currentTimeMillis() - REFRESH + AGAIN;
        Api.field().today(Net.to(day -> {
            if (!isDay(day)) {
                again.run();
            } else if (current == this && remember(day)) {
                LiveChannel.workChanged();
            }
        }, (status, message) -> again.run()));
    }

    /// Hands on a job, and takes for a failure what is none, see [#isDay(TodayDto)].
    private static Net.Ok<JobDto> whole(Net.Ok<JobDto> ok, Net.Failed failed) {
        return job -> {
            if (job != null && job.id() != null && job.id().length() > 0 && job.checklist() != null) {
                ok.got(job);
            } else {
                failed.failed(0, NOBODY);
            }
        };
    }

    /// Not the page of a network that wants a password first, or the like.
    private static boolean isDay(TodayDto day) {
        return day != null && day.me() != null && day.me().id() != null && day.me().id().length() > 0
                && day.jobs() != null;
    }

    private static void toMidnight(Calendar c) {
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
    }

    /// How much later than here a day begins where the company is: 0 unless the
    /// phone is in another time zone.
    ///
    /// Each day the server answers with says it anew. It is an hour off only on a phone
    /// in another zone than its company that has been offline since before the clocks
    /// changed in one of them, and then for the hour around midnight, until the next
    /// answer. That is not worth sending the company's time zone for.
    private long daysBeginLater() {
        long there = Preferences.get(DAY + name, 0L);
        if (there == 0) {
            return 0;
        }
        Calendar c = Calendar.getInstance();
        c.setTime(new Date(there));
        toMidnight(c);
        return there - c.getTime().getTime();
    }

    /// When the company's day that `now` is in began, where days begin `later`
    /// than on this phone.
    static long dayBegins(long now, long later) {
        Calendar c = Calendar.getInstance();
        c.setTime(new Date(now - later));
        toMidnight(c);
        return c.getTime().getTime() + later;
    }

    private TodayDto day(Session session) throws IOException {
        long later = daysBeginLater();
        long first = dayBegins(System.currentTimeMillis(), later);
        Calendar c = Calendar.getInstance();
        c.setTime(new Date(first - later));
        // As the server does: with nothing left today, the next day with work.
        long start = first;
        List<Job> day = null;
        for (int iter = 0; iter < HORIZON_DAYS; iter++) {
            long from = c.getTime().getTime() + later;
            c.add(Calendar.DAY_OF_MONTH, 1);
            List<Job> jobs = session.createQuery("select j from Job j where j.techId = :tech "
                    + "and j.plannedStart >= :from and j.plannedStart < :to order by j.plannedStart asc",
                    Job.class).setParameter("tech", techId).setParameter("from", Long.valueOf(from))
                    .setParameter("to", Long.valueOf(c.getTime().getTime() + later)).list();
            if (day == null) {
                day = jobs;
            }
            if (Work.hasWork(jobs, iter == 0)) {
                day = jobs;
                start = from;
                break;
            }
        }
        TechnicianDto me = Mappers.fromJson(Preferences.get(ME + name, null), TechnicianDto.class);
        List<JobDto> out = new ArrayList<JobDto>();
        int drive = 0;
        int done = 0;
        int busy = 0;
        String status = "AVAILABLE";
        for (Job job : day) {
            if (Catalog.CANCELLED.equals(job.getStatus())) {
                continue;
            }
            out.add(describe(session, job));
            drive += job.getTravelBefore();
            busy += job.getDurationMinutes();
            if (Catalog.COMPLETED.equals(job.getStatus())) {
                done++;
            }
            if (Catalog.isUnderWay(job.getStatus())) {
                status = job.getStatus();
            }
        }
        TechnicianDto now = new TechnicianDto(me.id(), me.name(), me.initials(), me.color(), me.skills(),
                me.homeLat(), me.homeLng(), me.homeLabel(), me.lat(), me.lng(), status, out.size(),
                Math.min(100, busy * 100 / 540), me.username());
        return new TodayDto(now, out, drive, done, start, clock(session).clockedInAt(techId));
    }

    public static void clock(final boolean in, final Net.Ok<TodayDto> ok, final Net.Failed failed) {
        choose(() -> local(ok, failed, session -> {
            current.clock(session).clock(current.techId, in);
            return current.day(session);
        }), () -> Api.field().clock(new ClockDto(in), Net.to(day -> {
            if (isDay(day)) {
                ok.got(day);
            } else {
                failed.failed(0, NOBODY);
            }
        }, failed)));
    }

    private TimeClock clock(final Session session) {
        ClockRules rules = session.find(ClockRules.class, ClockRules.ID);
        return new TimeClock(new TimeClock.Entries() {
            @Override
            public List<TimeEntry> open(String tech) {
                return session.createQuery("select t from TimeEntry t where t.techId = :tech "
                        + "and t.endAt = 0 order by t.startAt asc", TimeEntry.class)
                        .setParameter("tech", tech).list();
            }

            @Override
            public void insert(TimeEntry entry) {
                session.persist(entry);
            }

            @Override
            public void save(TimeEntry entry) {
                // It was read in this session, whose commit writes it.
                session.flush();
            }

            @Override
            public String nextId() {
                return id("te");
            }
        }, rules == null ? new ClockRules() : rules, System.currentTimeMillis());
    }

    private static String id(String prefix) {
        StringBuilder out = new StringBuilder(prefix);
        String uuid = Util.getUUID();
        for (int iter = 0; iter < uuid.length(); iter++) {
            if (uuid.charAt(iter) != '-') {
                out.append(uuid.charAt(iter));
            }
        }
        return out.toString();
    }

    // ------------------------------------------------------------- one job

    /// Whether this phone has that row.
    static boolean isHere(Class<?> type, String id) {
        return find(type, id) != null;
    }

    /// What a job on this phone is called, or null when it is not here.
    static String titleOf(String id) {
        Job job = find(Job.class, id);
        return job == null ? null : job.getTitle();
    }

    /// The job a picture belongs to, or null when it is not here.
    static String jobOfPicture(String reference) {
        if (current == null) {
            return null;
        }
        Session session = current.entities.openSession();
        try {
            for (JobPhoto photo : session.createQuery("select p from JobPhoto p where p.data = :ref", JobPhoto.class)
                    .setParameter("ref", reference).list()) {
                return photo.getJobId();
            }
            for (Signature s : session.createQuery("select s from Signature s where s.png = :ref", Signature.class)
                    .setParameter("ref", reference).list()) {
                return s.getJobId();
            }
            return null;
        } catch (RuntimeException broken) {
            Log.e(broken);
            return null;
        } finally {
            session.close();
        }
    }

    /// Whether a picture is what a customer signed with.
    static boolean isSignature(String reference) {
        String job = jobOfPicture(reference);
        Signature signature = job == null ? null : find(Signature.class, job);
        return signature != null && reference.equals(signature.getPng());
    }

    /// What a line of a checklist asks, or null when it is not here.
    static String questionOf(String id) {
        JobCheck check = find(JobCheck.class, id);
        return check == null ? null : check.getLabel();
    }

    private static <T> T find(Class<T> type, String id) {
        if (current == null) {
            return null;
        }
        Session session = current.entities.openSession();
        try {
            return session.find(type, id);
        } catch (RuntimeException broken) {
            Log.e(broken);
            return null;
        } finally {
            session.close();
        }
    }

    public static void job(final String id, final Net.Ok<JobDto> ok, final Net.Failed failed) {
        choose(id, () -> read(ok, failed, session -> current.describe(session, session.find(Job.class, id))),
                () -> Api.field().job(id, Net.to(whole(ok, failed), failed)));
    }

    private JobDto describe(Session session, Job job) {
        TechnicianDto me = Mappers.fromJson(Preferences.get(ME + name, null), TechnicianDto.class);
        return Work.describe(job, session.find(Site.class, job.getSiteId()), me.name(),
                checks(session, job.getId()), photos(session, job.getId()).size(), isSigned(session, job));
    }

    private static List<JobCheck> checks(Session session, String jobId) {
        return session.createQuery("select c from JobCheck c where c.jobId = :job order by c.ordinal asc",
                JobCheck.class).setParameter("job", jobId).list();
    }

    private static List<JobPhoto> photos(Session session, String jobId) {
        return session.createQuery("select p from JobPhoto p where p.jobId = :job"
                + " order by p.takenAt asc, p.id asc",
                JobPhoto.class).setParameter("job", jobId).list();
    }

    private static boolean isSigned(Session session, Job job) {
        return session.find(Signature.class, job.getId()) != null;
    }

    public static void setStatus(final String id, final StatusDto wanted, final Net.Ok<JobDto> ok,
            final Net.Failed failed) {
        // The hours in a transaction of their own: the server may turn the job
        // down, when the office gave it to somebody else, but not the hours. And
        // first, so that a phone that stops in between has a job that can still
        // be moved, which records them again, and not one without its hours.
        choose(id, () -> local(clocked -> local(ok, failed, session -> {
            Job job = session.find(Job.class, id);
            Work.move(job, session.find(Site.class, job.getSiteId()), wanted.status(), wanted.lat(),
                    wanted.lng(), System.currentTimeMillis());
            return current.describe(session, job);
        }), failed, session -> {
            Job job = session.find(Job.class, id);
            allow(Work.refuseStatus(job, wanted.status(), checks(session, id), isSigned(session, job)));
            current.clock(session).jobStatus(current.techId, id, wanted.status());
            return job;
        }), () -> Api.field().setStatus(id, wanted, Net.to(whole(ok, failed), failed)));
    }

    public static void saveChecklist(final String id, final ChecklistDto wanted, final Net.Ok<JobDto> ok,
            final Net.Failed failed) {
        choose(id, () -> local(ok, failed, session -> {
            Job job = session.find(Job.class, id);
            allow(Work.refuseChange(job, isSigned(session, job)));
            for (JobCheck row : checks(session, id)) {
                for (CheckDto answer : wanted.checklist()) {
                    if (answer.index() == row.getOrdinal()) {
                        String result = answer.result() == null ? "" : answer.result();
                        allow(Work.refuseAnswer(result));
                        row.setResult(result);
                        row.setNote(Work.note(answer.note()));
                    }
                }
            }
            if (wanted.notes() != null) {
                job.setNotes(Work.notes(wanted.notes()));
            }
            return current.describe(session, job);
        }), () -> Api.field().saveChecklist(id, wanted, Net.to(whole(ok, failed), failed)));
    }

    // -------------------------------------------------------- the pictures

    /// The photos of a job, oldest first. Of the newest [#PICTURES] that are not in
    /// `known` the picture as well.
    public static void photos(final String id, final Set<String> known, final Net.Ok<List<PhotoDto>> ok,
            final Net.Failed failed) {
        choose(id, () -> read(ok, failed, session -> {
            List<PhotoDto> out = new ArrayList<PhotoDto>();
            List<JobPhoto> all = photos(session, id);
            for (JobPhoto photo : all) {
                out.add(describe(photo, all.size() - out.size() <= PICTURES && !known.contains(photo.getId())
                        ? current.picture(photo.getData()) : null));
            }
            return out;
        }), () -> Api.field().photos(id, Net.to(ok, failed)));
    }

    private static PhotoDto describe(JobPhoto photo, String data) {
        return new PhotoDto(photo.getId(), photo.getJobId(), photo.getTakenAt(), photo.getNote(), data,
                photo.getDiagnosis().length() == 0 ? null
                        : Mappers.fromJson(photo.getDiagnosis(), DiagnosisDto.class));
    }

    /// A picture in Base64, or null while it is still on its way here or when this
    /// phone's copy of it is damaged: the rest of the record is there without it.
    private String picture(String data) throws IOException {
        if (!Work.isReference(data)) {
            return data;
        }
        byte[] content;
        try {
            content = sync.files().read(data);
        } catch (IOException damaged) {
            Log.e(damaged);
            // Not from in here, where the copy is being read.
            CN.callSerially(() -> {
                if (current == this) {
                    sync.files().fetch(data, again -> {
                        if (again != null && current == this) {
                            LiveChannel.workChanged();
                        }
                    });
                }
            });
            return null;
        }
        if (content == null) {
            awaited.add(data);
            return null;
        }
        return Base64.encodeNoNewline(content);
    }

    public static void addPhoto(final String id, final PhotoUploadDto wanted, final Net.Ok<PhotoDto> ok,
            final Net.Failed failed) {
        choose(id, () -> {
            final byte[] content = Base64.decode(wanted.data().getBytes());
            local(allowed -> store(content, failed, reference -> local(ok, failed, session -> {
                JobPhoto photo = new JobPhoto();
                photo.setId(id("p"));
                photo.setJobId(id);
                photo.setTakenAt(System.currentTimeMillis());
                photo.setNote(Work.note(wanted.note()));
                photo.setMime("image/png".equals(wanted.mime()) ? "image/png" : "image/jpeg");
                photo.setData(reference);
                session.persist(photo);
                return describe(photo, wanted.data());
            })), failed, session -> {
                Job job = session.find(Job.class, id);
                allow(Work.refusePhoto(job, isSigned(session, job), photos(session, id).size(),
                        content.length));
                return job;
            });
        }, () -> Api.field().addPhoto(id, wanted, Net.to(ok, failed)));
    }

    /// Stores a picture, which then goes to the server after the row that
    /// refers to it, in parts, going on where it was when a connection is lost.
    private static void store(byte[] content, Net.Failed failed, Net.Ok<String> stored) {
        String reference;
        try {
            reference = current.sync.files().add(content);
        } catch (IOException full) {
            Log.e(full);
            failed.failed(0, "This phone could not store that.");
            return;
        }
        stored.got(reference);
    }

    public static void sign(final String id, final SignatureDto wanted, final Net.Ok<SignatureDto> ok,
            final Net.Failed failed) {
        choose(id, () -> {
            final byte[] png = Base64.decode(wanted.png().getBytes());
            local(allowed -> store(png, failed, reference -> local(ok, failed, session -> {
                Job job = session.find(Job.class, id);
                Signature s = new Signature();
                s.setJobId(id);
                s.setSignerName(wanted.signerName().trim());
                s.setPng(reference);
                s.setSignedAt(System.currentTimeMillis());
                s.setLat(wanted.lat());
                s.setLng(wanted.lng());
                s.setReportHash(seal(session, job, s));
                session.persist(s);
                return describe(session, job, s, wanted.png());
            })), failed, session -> {
                Job job = session.find(Job.class, id);
                allow(Work.refuseSignature(job, checks(session, id), isSigned(session, job), wanted.signerName(),
                        png.length));
                return job;
            });
        }, () -> Api.field().sign(id, wanted, Net.to(ok, failed)));
    }

    public static void signature(final String id, final Net.Ok<SignatureDto> ok, final Net.Failed failed) {
        choose(id, () -> read(ok, failed, session -> {
            Signature s = session.find(Signature.class, id);
            if (s == null) {
                throw new Refusal("This job is not signed");
            }
            return describe(session, session.find(Job.class, id), s, current.picture(s.getPng()));
        }), () -> Api.field().signature(id, Net.to(ok, failed)));
    }

    private static String seal(Session session, Job job, Signature s) throws IOException {
        return Work.seal(job, checks(session, job.getId()), photos(session, job.getId()), s);
    }

    private static SignatureDto describe(Session session, Job job, Signature s, String png)
            throws IOException {
        return new SignatureDto(job.getId(), s.getSignerName(), png, s.getSignedAt(), s.getLat(), s.getLng(),
                s.getReportHash(),
                Work.isSealed(job, checks(session, job.getId()), photos(session, job.getId()), s));
    }
}
