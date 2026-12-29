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
package com.codename1.orm.sync;

import com.codename1.db.Database;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Models;
import com.codename1.impl.orm.SessionSqlAccess;
import com.codename1.impl.orm.sync.FileStore;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.impl.orm.sync.SyncJournal;
import com.codename1.impl.orm.sync.SyncStore;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.JSONParser;
import com.codename1.io.JSONWriter;
import com.codename1.io.Log;
import com.codename1.io.NetworkEvent;
import com.codename1.io.NetworkManager;
import com.codename1.io.NetworkTypeListener;
import com.codename1.orm.EntityManager;
import com.codename1.ui.CN;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Timer;

/// Keeps the `@Synced` entities of a device's database and a server in step.
///
/// While it runs it sends each local transaction soon after its commit, tries
/// again when a network appears, and asks for the server's changes at the
/// interval of [#setPollInterval(int)]. An app that learns of a change another
/// way, from a push message or a WebSocket, calls [#syncNow()].
///
/// The server decides who may read and write what, so its requests have to say
/// who the user is. Give the server's address an authorizer:
///
/// ```java
/// void signedIn(RequestAuthorizer authorizer) {
///     NetworkManager.getInstance().setAuthorizer("https://api.example.com", authorizer);
/// }
/// ```
///
/// Use it on the EDT only. It needs one database per user: rows and unsent
/// edits of one must not be seen, or sent, by another.
///
/// #### When the app is not open
///
/// A [com.codename1.background.BackgroundWorker] can open the database and call
/// [#syncNow(SuccessCallback)], whose callback is what completes the work. Its
/// `performWork` may run on another thread, so both go into a
/// [CN#callSerially(Runnable)] there.
public final class EntitySync {
    /// The code of a failure the server has no part in.
    private static final int ON_DEVICE = -1;
    /// Rows written in one go. A step has to fit between two frames.
    private static final int STEP_ROWS = 25;
    private static final int PAGE_ROWS = 500;
    private static final int TRANSACTIONS = 50;
    private static final int BUSY_DELAY = 30;
    private static final int EDIT_DELAY = 300;
    private static final int FILE_RETRY = 30000;
    private static final int MIN_BACKOFF = 1000;
    private static final int MAX_BACKOFF = 300000;
    /// A connection that is silent for this long is taken for lost.
    static final int READ_TIMEOUT = 120000;
    static final String STOPPED = "Stopped";

    private final Database database;
    private final SyncStore store;
    private final String url;
    private final SyncFiles files;
    private final List<EntitySyncListener> listeners = new ArrayList<EntitySyncListener>();
    private final Runnable edited = new Runnable() {
        @Override
        public void run() {
            statusChanged();
            if (syncing) {
                again = true;
            } else {
                schedule(EDIT_DELAY);
            }
        }
    };
    private final NetworkTypeListener network = new NetworkTypeListener() {
        @Override
        public void onNetworkTypeChanged(int oldType, int newType, boolean vpnActive) {
            if (newType != NetworkManager.NETWORK_TYPE_NONE) {
                syncNow();
            }
        }
    };
    private List<SuccessCallback<Boolean>> waiting = new ArrayList<SuccessCallback<Boolean>>();
    private int pollInterval = 60000;
    private boolean started;
    private boolean syncing;
    /// Whether the last request had edits in it.
    private boolean pushed;
    /// How many go into one request.
    private int transactions = TRANSACTIONS;
    private boolean again;
    /// Whether the server could not store an edit in this sync. No more are sent
    /// until the next, which is no reason not to read what there is.
    private boolean unstored;
    /// Whether a timer started this sync, and nobody asked for it since.
    private boolean automatic;
    private int failures;
    /// Why the last pass over the files failed, how long to wait after it and until
    /// when. Files that failed rest until then, unless somebody asks for a sync.
    private String fileError;
    private int fileCode;
    private int fileDelay;
    private long filesAt;
    private int wanted;
    /// Counts the calls to [#stop()].
    private int stops;
    /// How many there were when this sync was asked for.
    private int asked;
    private String error;
    private int errorCode;
    private Date lastSync;
    /// The timers that have not gone off. Each has a thread of its own, on iOS
    /// also after it was cancelled, so a sync put off does not get another: the
    /// one there is goes off too early and waits for the rest. A new one goes off
    /// before all the others.
    private final List<Alarm> alarms = new ArrayList<Alarm>();
    /// When to sync next, or 0 for not by itself.
    private long due;
    /// How long that was away when it was decided.
    private int delay;
    /// Whether that is for the next poll and nothing else.
    private boolean polls;

    private EntitySync(Database database, SyncStore store, FileStore fileStore, String url, String mark) {
        this.database = database;
        this.store = store;
        this.url = url;
        this.files = new SyncFiles(this, database, fileStore, url, mark);
    }

    /// Prepares sync for a database whose entity tables exist already.
    ///
    /// The first time after an entity became `@Synced` this queues the rows its table
    /// has, all of them before it returns.
    ///
    /// - `url`: the server's sync address, without a query
    /// - `user`: who is signed in. The database remembers it and is refused for
    ///   anybody else.
    public static EntitySync open(EntityManager entities, String url, String user) throws IOException {
        if (entities == null || url == null || user == null || user.length() == 0) {
            throw new IllegalArgumentException("entities/url/user is missing");
        }
        // The files are at an address below it.
        String address = url;
        while (address.endsWith("/")) {
            address = address.substring(0, address.length() - 1);
        }
        if (address.length() == 0) {
            throw new IllegalArgumentException("The address of the sync server is empty");
        }
        // Also refused by the request, when nobody is there to be told.
        if (!url.regionMatches(true, 0, "http://", 0, 7) && !url.regionMatches(true, 0, "https://", 0, 8)) {
            throw new IllegalArgumentException("The address of the sync server is not http or https: " + url);
        }
        if (url.indexOf('?') >= 0 || url.indexOf('#') >= 0) {
            throw new IllegalArgumentException("The address of the sync server takes no query: " + url);
        }
        SyncStore store = new SyncStore(new SessionSqlAccess(entities.database(), true), Models.snapshot());
        store.open(user);
        FileStore files = new FileStore(new SessionSqlAccess(entities.database(), true), Models.snapshot());
        files.open();
        files.collect(System.currentTimeMillis() - SyncFiles.UNUSED);
        return new EntitySync(entities.database(), store, files, address, SyncCodec.mark(user));
    }

    /// The files that `@SyncedFile` fields refer to.
    public SyncFiles files() {
        return files;
    }

    /// Syncs now and from here on, until [#stop()].
    public void start() {
        if (!started) {
            started = true;
            SyncJournal.addListener(edited);
            NetworkManager.getInstance().addNetworkTypeListener(network);
        }
        syncNow();
    }

    /// Stops syncing by itself. Edits go on being recorded and are sent after the
    /// next [#start()]. A request under way is finished, and the rest waits.
    public void stop() {
        stops++;
        if (started) {
            started = false;
            due = 0;
            for (Alarm alarm : alarms) {
                alarm.timer.cancel();
            }
            alarms.clear();
            SyncJournal.removeListener(edited);
            NetworkManager.getInstance().removeNetworkTypeListener(network);
        }
    }

    /// How often to ask for the server's changes while started, in milliseconds;
    /// one minute unless set, 0 for never.
    public void setPollInterval(int millis) {
        if (millis < 0) {
            throw new IllegalArgumentException("millis < 0");
        }
        pollInterval = millis;
        if (started && !syncing) {
            if (polls) {
                due = 0;
            }
            schedulePoll();
        }
    }

    /// Adds a listener.
    public void addListener(EntitySyncListener listener) {
        listeners.add(listener);
    }

    /// Removes a listener.
    public void removeListener(EntitySyncListener listener) {
        listeners.remove(listener);
    }

    /// Sends and fetches everything there is, started or not.
    public void syncNow() {
        syncNow(null);
    }

    /// Sends and fetches everything there is, started or not.
    ///
    /// - `done`: told true when the rows are in step and the server took and gave
    ///   the files it could, false when it could not be reached or did not take
    ///   part, see [#getError()]; null for nobody. A file it refused, or has no row
    ///   for yet, is still in [SyncFiles#getPendingCount()] or has a
    ///   [SyncFiles#getRefusal(String)].
    public void syncNow(SuccessCallback<Boolean> done) {
        if (done != null) {
            waiting.add(done);
        }
        automatic = false;
        begin();
    }

    private void begin() {
        due = 0;
        asked = stops;
        if (syncing) {
            again = true;
            return;
        }
        syncing = true;
        unstored = false;
        wanted = 0;
        statusChanged();
        round();
    }

    /// Whether a sync is under way, of the rows or of the files after them. The
    /// database must stay open until it is not, also after [#stop()].
    public boolean isSyncing() {
        return syncing || files.isBusy();
    }

    /// When all rows were last exchanged, or null if that did not happen since
    /// this object was opened. Files go after them.
    public Date getLastSync() {
        return lastSync;
    }

    /// Why the last sync failed, also when only a file did, or null when it did not.
    public String getError() {
        return error;
    }

    /// The HTTP status of the last failure, such as 401 for a user who has to
    /// sign in again, or 409 when the sign-in is not that of the user this
    /// database belongs to; 0 when there was no answer that arrived whole, or no
    /// failure, and -1 when it was this device that failed, such as one without
    /// room, or was told to stop.
    public int getErrorCode() {
        return errorCode;
    }

    /// How many local transactions are waiting for the server to confirm them.
    /// Those it refused are not counted, see [#getRefused()]: only when there are
    /// none of either does the server have everything that was done here.
    public int getPendingCount() throws IOException {
        return store.pending();
    }

    /// The transactions the server refused, oldest first.
    public List<RefusedEdit> getRefused() throws IOException {
        List<RefusedEdit> result = new ArrayList<RefusedEdit>();
        for (SyncStore.Tx tx : store.refused()) {
            result.add(new RefusedEdit(tx));
        }
        return result;
    }

    /// Sends a refused transaction again, as one with all that waited behind it (see
    /// [RefusedEdit]). The server takes that as a whole or refuses it as a whole. So
    /// first correct the rows as usual, then retry.
    public void retry(RefusedEdit edit) throws IOException {
        requireIdle();
        store.retry(edit.id());
        settled();
    }

    /// Takes a refused transaction back. Its rows show the server's values
    /// again, with the later edits still made to them. A row it created goes,
    /// and what was edited in that row with it.
    public void discard(RefusedEdit edit) throws IOException {
        requireIdle();
        store.discard(edit.id());
        settled();
    }

    /// The conflicts nobody has settled, oldest first.
    public List<EditConflict> getConflicts() throws IOException {
        List<EditConflict> result = new ArrayList<EditConflict>();
        for (SyncStore.Conflict conflict : store.conflicts()) {
            result.add(new EditConflict(conflict));
        }
        return result;
    }

    /// Accepts what was stored and forgets the conflict. Conflicts about the other
    /// columns of one reference go with it.
    public void dismiss(EditConflict conflict) throws IOException {
        requireIdle();
        store.dismiss(conflict.conflict());
        statusChanged();
    }

    /// Makes this device's side of a conflict a new edit: stores its value,
    /// brings back the row it had changed, or deletes the one it had deleted. A
    /// reference that takes several columns is settled whole.
    ///
    /// Fails, and keeps the conflict, when it is about a field of a row that is not
    /// on this device any more; there is only [#dismiss(EditConflict)] then.
    public void keepDevice(EditConflict conflict) throws IOException {
        requireIdle();
        store.keepDevice(conflict.conflict());
        settled();
    }

    private void requireIdle() throws IOException {
        if (database.isInTransaction()) {
            throw new IOException("Commit or roll back the open transaction first");
        }
    }

    private void settled() {
        rowsChanged();
        statusChanged();
        nudge();
    }

    // ------------------------------------------------------------ the rounds

    /// One request. Everything here runs on the EDT, a step at a time, except
    /// reading the reply off the network.
    private void round() {
        if (asked != stops) {
            finish(STOPPED, ON_DEVICE);
            return;
        }
        if (database.isInTransaction()) {
            // The app is in the middle of an edit it will finish shortly.
            later(new Runnable() {
                @Override
                public void run() {
                    round();
                }
            });
            return;
        }
        again = false;
        Map<String, Object> request;
        try {
            request = store.request(unstored ? 0 : transactions, PAGE_ROWS);
        } catch (IOException | RuntimeException failure) {
            // Also of an entity's constructor or converter.
            Log.e(failure);
            finish(reason(failure), ON_DEVICE);
            return;
        }
        List<?> push = (List<?>) request.get("push");
        try {
            NetworkManager.getInstance().addToQueue(new Post(JSONWriter.toJson(request), push));
        } catch (RuntimeException failure) {
            Log.e(failure);
            finish(reason(failure), ON_DEVICE);
        }
    }

    /// A server, or one in front of it, takes no request of this size. Edits then
    /// go one transaction at a time, and one that is too large alone is handed
    /// back to the user. When it was not about edits it is a failure like others.
    private void cut(final List<?> push, final String message, final int code) {
        if (push.isEmpty()) {
            finish(message, code);
            return;
        }
        if (database.isInTransaction()) {
            // It would be undone with that one.
            later(new Runnable() {
                @Override
                public void run() {
                    cut(push, message, code);
                }
            });
            return;
        }
        if (push.size() == 1) {
            try {
                store.tooLarge(String.valueOf(((Map<?, ?>) push.get(0)).get("id")));
            } catch (IOException failure) {
                Log.e(failure);
                finish(message, code);
                return;
            }
        }
        transactions = 1;
        round();
    }

    /// Runs `what` when the transaction that is open may be over.
    static void later(Runnable what) {
        new Later(what);
    }

    /// A timer has a thread, which is there until it is cancelled.
    private static final class Later implements Runnable {
        private final Runnable what;
        private final Timer timer;

        Later(Runnable what) {
            this.what = what;
            timer = CN.setTimeout(BUSY_DELAY, this);
        }

        @Override
        public void run() {
            timer.cancel();
            what.run();
        }
    }

    private void answered(Map<?, ?> answer, boolean pushed, int asked) {
        try {
            if (asked != stops && !store.isBound()) {
                // The first answer ever, after somebody may have signed out
                // and somebody else in: it could be about that user.
                if (this.asked == stops) {
                    // Whoever wanted a sync since then gets one of its own.
                    round();
                } else {
                    finish("Stopped before the first sync was done", ON_DEVICE);
                }
                return;
            }
        } catch (IOException | RuntimeException failure) {
            // Also of an entity's constructor or converter.
            Log.e(failure);
            finish(reason(failure), ON_DEVICE);
            return;
        }
        if (!(answer.get("scopes") instanceof Map) || !(answer.get("results") instanceof List)
                || pushed && ((List<?>) answer.get("results")).isEmpty()) {
            finish("The address did not answer as a sync server: " + url, 200);
            return;
        }
        if (answer.get("end") == null) {
            // The parser takes what there is of an answer that was cut off. How
            // far to read on comes before the rows, which would be skipped.
            finish("The answer did not arrive whole", 0);
            return;
        }
        this.pushed = pushed;
        apply(new SyncStore.Reply(answer));
    }

    private void apply(final SyncStore.Reply reply) {
        if (database.isInTransaction()) {
            later(new Runnable() {
                @Override
                public void run() {
                    apply(reply);
                }
            });
            return;
        }
        boolean goOn;
        try {
            store.apply(reply, STEP_ROWS);
            if (!reply.isDone()) {
                rowsChanged();
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        apply(reply);
                    }
                });
                return;
            }
            rowsChanged();
            // Rows that could not be stored are asked for again as long as that
            // gets somewhere; the rest waits for the next sync.
            int missing = store.wanted();
            unstored |= reply.isRetry();
            goOn = reply.isMore() || missing > 0 && (wanted == 0 || missing < wanted)
                    || !unstored && (again || (!pushed || reply.isSettled()) && store.canPush());
            wanted = missing;
        } catch (IOException | RuntimeException failure) {
            // Also of an entity's constructor or converter.
            Log.e(failure);
            finish(reason(failure), ON_DEVICE);
            return;
        }
        statusChanged();
        // A listener may just have made an edit.
        if (goOn || again && !unstored) {
            round();
        } else if (unstored) {
            finish("The server could not store an edit and will be asked again", 200, true);
        } else {
            finish(null, 0);
        }
    }

    private void finish(String failure, int code) {
        finish(failure, code, failure == null);
    }

    /// `read` is whether the rows of the server are all here, and the files next.
    private void finish(String failure, int code, boolean read) {
        syncing = false;
        transactions = TRANSACTIONS;
        error = failure;
        errorCode = failure == null ? 0 : code;
        if (failure == null) {
            failures = 0;
            lastSync = new Date();
            schedulePoll();
        } else {
            int delay = MIN_BACKOFF;
            for (int i = 0; i < failures && delay < MAX_BACKOFF; i++) {
                delay *= 2;
            }
            failures++;
            schedule(delay < MAX_BACKOFF ? delay : MAX_BACKOFF);
        }
        List<SuccessCallback<Boolean>> told = waiting;
        waiting = new ArrayList<SuccessCallback<Boolean>>();
        // Not before the pause after their last failure is over, unless the clock was
        // set back.
        long rest = filesAt - System.currentTimeMillis();
        boolean resting = automatic && rest > MIN_BACKOFF && rest <= fileDelay;
        if (failure == null) {
            files.run(told, asked, resting);
        } else {
            if (read) {
                // First, so that whoever is told sees that it goes on.
                files.run(new ArrayList<SuccessCallback<Boolean>>(), asked, resting);
            }
            for (SuccessCallback<Boolean> callback : told) {
                tell(callback, false);
            }
        }
        statusChanged();
    }

    static void tell(SuccessCallback<Boolean> callback, boolean good) {
        try {
            callback.onSucess(Boolean.valueOf(good));
        } catch (RuntimeException failure) {
            // The others are still to be told.
            Log.e(failure);
        }
    }

    /// A file could not be moved. `pass` is whether all of them had their turn, and
    /// not only one somebody wants to see: then the next waits, longer each time.
    void filesFailed(String failure, int code, boolean pass) {
        fileError = failure;
        fileCode = code;
        if (pass) {
            fileDelay = fileDelay == 0 ? FILE_RETRY : Math.min(MAX_BACKOFF, fileDelay * 2);
            filesAt = System.currentTimeMillis() + fileDelay;
        }
        filesWait(pass ? fileDelay : FILE_RETRY);
    }

    /// Some files were left for later, because they failed before.
    void filesRest() {
        filesWait((int) Math.max(MIN_BACKOFF, Math.min(filesAt - System.currentTimeMillis(), fileDelay)));
    }

    private void filesWait(int millis) {
        if (failures == 0) {
            error = fileError;
            errorCode = fileCode;
            // A sync that is under way gets to the files itself.
            schedule(millis);
        }
    }

    /// No file is left that failed.
    void filesDone() {
        fileDelay = 0;
        filesAt = 0;
    }

    /// How often [#stop()] was called.
    int stops() {
        return stops;
    }

    /// There is something to do now, if it is running.
    void nudge() {
        if (started) {
            syncNow();
        }
    }

    /// Syncs after `millis`, or when it was going to if that is earlier. So edits
    /// that follow each other closely do not put it off for ever.
    private boolean schedule(int millis) {
        if (!started || syncing) {
            return false;
        }
        long at = System.currentTimeMillis() + millis;
        polls = false;
        if (due != 0 && due <= at) {
            // The timer for that can be late: it stands still while the device sleeps.
            arm(at, millis);
            return false;
        }
        due = at;
        delay = millis;
        arm(at, millis);
        return true;
    }

    /// Has a timer go off in `millis`, unless one is sure to do so before. When it
    /// was meant to go off does not tell that, how long it was given does.
    private void arm(long at, int millis) {
        for (Alarm pending : alarms) {
            if (pending.millis <= millis) {
                return;
            }
        }
        alarms.add(new Alarm(at, millis));
    }

    private void schedulePoll() {
        if (pollInterval > 0 && schedule(pollInterval)) {
            polls = true;
        }
    }

    /// Syncs when it is time to, and otherwise waits for the rest of it.
    private final class Alarm implements Runnable {
        private final long at;
        private final int millis;
        private final Timer timer;

        Alarm(long at, int millis) {
            this.at = at;
            this.millis = millis;
            timer = CN.setTimeout(millis, this);
        }

        @Override
        public void run() {
            timer.cancel();
            if (!alarms.remove(this) || due == 0) {
                return;
            }
            if (due <= at) {
                if (!syncing) {
                    automatic = true;
                }
                begin();
            } else {
                // Never longer than was asked for, whatever became of the clock.
                arm(due, (int) Math.min(due - at, delay));
            }
        }
    }

    private void rowsChanged() {
        List<String> names = store.takeChanged();
        if (names.isEmpty()) {
            return;
        }
        Map<String, EntityModel<?>> models = Models.snapshot();
        List<Class<?>> classes = new ArrayList<Class<?>>();
        for (String name : names) {
            classes.add(models.get(name).type());
        }
        for (EntitySyncListener listener : new ArrayList<EntitySyncListener>(listeners)) {
            try {
                listener.rowsChanged(classes);
            } catch (RuntimeException failure) {
                // Not the end of a sync that is in the middle of its work.
                Log.e(failure);
            }
        }
    }

    void statusChanged() {
        for (EntitySyncListener listener : new ArrayList<EntitySyncListener>(listeners)) {
            try {
                listener.statusChanged(this);
            } catch (RuntimeException failure) {
                Log.e(failure);
            }
        }
    }

    static String reason(Throwable failure) {
        return failure.getMessage() == null ? failure.toString() : failure.getMessage();
    }

    /// The request. A reply can hold hundreds of rows, so it is parsed on the
    /// network thread.
    private final class Post extends ConnectionRequest {
        private final List<?> push;
        private final int asked = stops;
        private Map<?, ?> answer;
        private boolean reading;
        private boolean failed;
        /// Whether the sync went on with what came of this. Used on the EDT.
        private boolean over;

        Post(String body, List<?> push) {
            this.push = push;
            setUrl(url);
            setPost(true);
            setHttpMethod("POST");
            setContentType("application/json");
            setRequestBody(body);
            setReadResponseForErrors(false);
            // Being offline is ordinary here: nothing for the application's
            // network error dialog. This class reports it in getError().
            setFailSilently(true);
            setReadTimeout(READ_TIMEOUT);
            addExceptionListener(new ActionListener<NetworkEvent>() {
                @Override
                public void actionPerformed(NetworkEvent event) {
                    failed((reading ? "The answer did not arrive whole: " : "No connection: ")
                            + reason(event.getError()), 0);
                }
            });
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            reading = true;
            JSONParser parser = new JSONParser();
            // A field that is null and one that was not sent are two things.
            parser.setIncludeNullsInstance(true);
            answer = parser.parseJSON(new InputStreamReader(input, "UTF-8"));
        }

        @Override
        protected void postResponse() {
            if (failed || over) {
                return;
            }
            over = true;
            if (answer == null) {
                finish("The server sent nothing", getResponseCode());
            } else {
                answered(answer, !push.isEmpty(), asked);
            }
        }

        @Override
        protected void handleErrorResponseCode(final int code, final String message) {
            failed("The server answered " + code + (message == null ? "" : " " + message), code);
        }

        /// An urgent request of the application ends the one that is running, and
        /// nobody else would say so.
        @Override
        public void kill() {
            super.kill();
            failed("The request was ended", 0);
        }

        private void failed(final String message, final int code) {
            failed = true;
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    if (over) {
                        return;
                    }
                    over = true;
                    if (code == 413) {
                        cut(push, message, code);
                    } else {
                        finish(message, code);
                    }
                }
            });
        }

        @Override
        public boolean equals(Object other) {
            return this == other;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }
}
