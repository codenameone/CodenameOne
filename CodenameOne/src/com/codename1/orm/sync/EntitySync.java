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
/// [#syncNow(SuccessCallback)], whose callback is what completes the work.
public final class EntitySync {
    /// Rows written in one go. A step has to fit between two frames.
    /// The code of a failure the server has no part in.
    private static final int ON_DEVICE = -1;
    private static final int STEP_ROWS = 25;
    private static final int PAGE_ROWS = 500;
    private static final int TRANSACTIONS = 50;
    private static final int BUSY_DELAY = 30;
    private static final int EDIT_DELAY = 300;
    private static final int FILE_RETRY = 30000;
    private static final int MIN_BACKOFF = 1000;
    private static final int MAX_BACKOFF = 300000;

    private final Database database;
    private final SyncStore store;
    private final String url;
    private final SyncFiles files;
    private final List<EntitySyncListener> listeners = new ArrayList<EntitySyncListener>();
    private final Runnable edited = new Runnable() {
        @Override
        public void run() {
            statusChanged();
            schedule(EDIT_DELAY);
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
    /// How many go into one request.
    private int transactions = TRANSACTIONS;
    private boolean again;
    private int failures;
    private int wanted;
    /// Counts the calls to [#stop()].
    private int stops;
    private String error;
    private int errorCode;
    private Date lastSync;
    /// Only the newest timer acts; an older one finds another object here.
    private Object timer;

    private EntitySync(Database database, SyncStore store, FileStore fileStore, String url) {
        this.database = database;
        this.store = store;
        this.url = url;
        this.files = new SyncFiles(this, database, fileStore, url);
    }

    /// Prepares sync for a database whose entity tables exist already.
    ///
    /// - `url`: the server's sync address
    /// - `user`: who is signed in. The database remembers it and is refused for
    ///   anybody else.
    public static EntitySync open(EntityManager entities, String url, String user) throws IOException {
        if (entities == null || url == null || user == null || user.length() == 0) {
            throw new IllegalArgumentException("entities/url/user is missing");
        }
        SyncStore store = new SyncStore(new SessionSqlAccess(entities.database(), true), Models.snapshot());
        store.open(user);
        FileStore files = new FileStore(new SessionSqlAccess(entities.database(), true), Models.snapshot());
        files.open();
        files.collect(System.currentTimeMillis() - SyncFiles.UNUSED);
        return new EntitySync(entities.database(), store, files, url);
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
    /// next [#start()]. A request under way is finished.
    public void stop() {
        stops++;
        if (started) {
            started = false;
            timer = null;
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
        if (started && !syncing && failures == 0) {
            schedule(millis);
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
    /// - `done`: told true when nothing was left to exchange, rows or files, false when the
    ///   server could not be reached or did not take part; null for nobody
    public void syncNow(SuccessCallback<Boolean> done) {
        if (done != null) {
            waiting.add(done);
        }
        timer = null;
        if (syncing) {
            again = true;
            return;
        }
        syncing = true;
        wanted = 0;
        statusChanged();
        round();
    }

    /// Whether a sync is under way.
    public boolean isSyncing() {
        return syncing;
    }

    /// When everything was last exchanged, or null if that did not happen since
    /// this object was opened.
    public Date getLastSync() {
        return lastSync;
    }

    /// Why the last sync failed, or null when it did not.
    public String getError() {
        return error;
    }

    /// The HTTP status of the last failure, such as 401 for a user who has to
    /// sign in again, or 409 when the sign-in is not that of the user this
    /// database belongs to; 0 when there was no answer or no failure, and -1 when
    /// it was this device that failed, such as one without room.
    public int getErrorCode() {
        return errorCode;
    }

    /// How many local transactions the server has not confirmed yet.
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

    /// Sends a refused transaction again, as one with the later edits to its
    /// rows. So first correct the rows as usual, then retry.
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

    /// Accepts what was stored and forgets the conflict.
    public void dismiss(EditConflict conflict) throws IOException {
        requireIdle();
        store.dismiss(conflict.conflict().id);
        statusChanged();
    }

    /// Makes this device's side of a conflict a new edit: stores its value,
    /// brings back the row it had changed, or deletes the one it had deleted.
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
        if (database.isInTransaction()) {
            // The app is in the middle of an edit it will finish shortly.
            later(BUSY_DELAY, new Runnable() {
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
            request = store.request(transactions, PAGE_ROWS);
        } catch (IOException failure) {
            Log.e(failure);
            finish(failure.getMessage(), ON_DEVICE);
            return;
        }
        List<?> push = (List<?>) request.get("push");
        NetworkManager.getInstance().addToQueue(new Post(JSONWriter.toJson(request), push));
    }

    /// A server, or one in front of it, takes no request of this size. Edits then
    /// go one transaction at a time, and one that is too large alone is handed
    /// back to the user. False when it was not about edits.
    private boolean cut(List<?> push) {
        if (push.isEmpty()) {
            return false;
        }
        if (push.size() == 1) {
            try {
                store.tooLarge(String.valueOf(((Map<?, ?>) push.get(0)).get("id")));
            } catch (IOException failure) {
                Log.e(failure);
                return false;
            }
        }
        transactions = 1;
        round();
        return true;
    }

    private static void later(int millis, Runnable what) {
        CN.setTimeout(millis, what);
    }

    private void answered(Map<?, ?> answer, boolean pushed, int asked) {
        try {
            if (asked != stops && !store.isBound()) {
                // The first answer ever, after somebody may have signed out
                // and somebody else in: it could be about that user.
                finish("Stopped before the first sync was done", ON_DEVICE);
                return;
            }
        } catch (IOException failure) {
            Log.e(failure);
            finish(failure.getMessage(), ON_DEVICE);
            return;
        }
        if (!(answer.get("scopes") instanceof Map) || !(answer.get("results") instanceof List)
                || pushed && ((List<?>) answer.get("results")).isEmpty()) {
            finish("The address did not answer as a sync server: " + url, 200);
            return;
        }
        apply(new SyncStore.Reply(answer));
    }

    private void apply(final SyncStore.Reply reply) {
        if (database.isInTransaction()) {
            later(BUSY_DELAY, new Runnable() {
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
            goOn = !reply.isRetry() && (again || reply.isMore() || store.canPush()
                    || missing > 0 && (wanted == 0 || missing < wanted));
            wanted = missing;
        } catch (IOException failure) {
            Log.e(failure);
            finish(failure.getMessage(), ON_DEVICE);
            return;
        }
        statusChanged();
        if (goOn) {
            round();
        } else if (reply.isRetry()) {
            finish("The server could not store an edit and will be asked again", 200);
        } else {
            finish(null, 0);
        }
    }

    private void finish(String failure, int code) {
        syncing = false;
        transactions = TRANSACTIONS;
        error = failure;
        errorCode = failure == null ? 0 : code;
        if (failure == null) {
            failures = 0;
            lastSync = new Date();
            schedule(pollInterval);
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
        if (failure == null) {
            files.run(told);
        } else {
            for (SuccessCallback<Boolean> callback : told) {
                callback.onSucess(Boolean.FALSE);
            }
        }
        statusChanged();
    }

    /// A file could not be moved; the next sync goes on with it.
    void filesFailed() {
        if (failures == 0) {
            schedule(pollInterval > 0 && pollInterval < FILE_RETRY ? pollInterval : FILE_RETRY);
        }
    }

    /// There is something to do now, if it is running.
    void nudge() {
        if (started) {
            syncNow();
        }
    }

    /// Syncs after `millis`, instead of when it was going to.
    private void schedule(int millis) {
        if (!started || millis == 0) {
            return;
        }
        if (syncing) {
            again = true;
            return;
        }
        final Object mine = new Object();
        timer = mine;
        later(millis, new Runnable() {
            @Override
            public void run() {
                if (timer == mine && started) { //NOPMD CompareObjectsWithEquals - identity is the point
                    syncNow();
                }
            }
        });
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

    /// The request. A reply can hold hundreds of rows, so it is parsed on the
    /// network thread.
    private final class Post extends ConnectionRequest {
        private final List<?> push;
        private final int asked = stops;
        private Map<?, ?> answer;
        private boolean failed;

        Post(String body, List<?> push) {
            this.push = push;
            setUrl(url);
            setPost(true);
            setHttpMethod("POST");
            setContentType("application/json");
            setRequestBody(body);
            setDuplicateSupported(true);
            setReadResponseForErrors(false);
            // Being offline is ordinary here: nothing for the application's
            // network error dialog. This class reports it in getError().
            setFailSilently(true);
            addExceptionListener(new ActionListener<NetworkEvent>() {
                @Override
                public void actionPerformed(NetworkEvent event) {
                    failed("No connection: " + event.getError().getMessage(), 0);
                }
            });
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            JSONParser parser = new JSONParser();
            // A field that is null and one that was not sent are two things.
            parser.setIncludeNullsInstance(true);
            answer = parser.parseJSON(new InputStreamReader(input, "UTF-8"));
        }

        @Override
        protected void postResponse() {
            if (failed) {
                // Reported already; this is called after an error too.
                return;
            }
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

        private void failed(final String message, final int code) {
            failed = true;
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    if (code != 413 || !cut(push)) {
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
