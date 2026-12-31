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
import com.codename1.impl.orm.sync.FileStore;
import com.codename1.impl.orm.sync.SyncCodec;
import com.codename1.io.ConnectionRequest;
import com.codename1.io.Data;
import com.codename1.io.Log;
import com.codename1.io.NetworkEvent;
import com.codename1.io.NetworkManager;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.ui.events.ActionListener;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The files of the rows a device syncs: photos, signatures, recordings.
///
/// Store the content, and the reference in a `@SyncedFile` field:
///
/// ```java
/// @Entity
/// @Synced
/// class Photo {
///     @Id(autoIncrement = false)
///     String id;
///     @SyncedFile
///     String image;
/// }
///
/// void store(EntitySync sync, Session session, byte[] jpeg) throws IOException {
///     Photo photo = new Photo();
///     photo.id = Util.getUUID();
///     photo.image = sync.files().add(jpeg);
///     session.persist(photo);
/// }
/// ```
///
/// The row is sent first and the content after it, in parts, one file at a time
/// and beside the rows. A transfer that was cut off goes on where it stopped.
/// The content is kept in the app's database, so it is there offline.
///
/// Files of rows made elsewhere are read with [#fetch(String, SuccessCallback)]
/// when they are needed, or all of them ahead of time after
/// [#setDownloadAll(boolean)].
///
/// Use it on the EDT only.
public final class SyncFiles {
    /// How long a reason of the server may be.
    private static final int WORDS = 1000;
    /// How often the server may lose what it has of a file before the rest gets
    /// its turn.
    private static final int RESTARTS = 2;
    /// How many files the server may fail at before the rest waits.
    private static final int ERRORS = 3;
    /// How long a file is kept at least after no row referred to it any more, in
    /// milliseconds: from the opening of the database that finds that to the one
    /// that deletes it.
    static final long UNUSED = 24L * 60 * 60 * 1000;

    private final EntitySync sync;
    private final Database database;
    private final FileStore store;
    private final String url;
    /// Whose files these are, for the server.
    private final String mark;
    private final Map<String, List<SuccessCallback<byte[]>>> asked =
            new LinkedHashMap<String, List<SuccessCallback<byte[]>>>();
    /// What the server did not take or have since the last sync.
    private final Set<String> skip = new HashSet<String>();
    /// What the server could not deal with. They go last, or one that never works
    /// would keep those behind it from their turn.
    private final Set<String> last = new HashSet<String>();
    private List<SuccessCallback<Boolean>> waiting = new ArrayList<SuccessCallback<Boolean>>();
    /// The file some parts of which have just arrived: it is not looked for again.
    private String partly;
    /// How often the server had no more of a file after a part than before.
    private final Map<String, Integer> stalled = new HashMap<String, Integer>();
    /// Whether to move everything there is, and not only what is asked for.
    private boolean all;
    /// Whether what is in [#last] has to wait for another pass.
    private boolean resting;
    private boolean downloadAll;
    private boolean busy;
    /// The calls to [EntitySync#stop()] when somebody last wanted a file moved.
    private int stops;
    private String error;
    private int errorCode;
    private int errors;

    SyncFiles(EntitySync sync, Database database, FileStore store, String url, String mark) {
        this.sync = sync;
        this.database = database;
        this.store = store;
        this.url = url;
        this.mark = mark;
    }

    /// Stores a file on this device and answers its reference, for a
    /// `@SyncedFile` field. In a transaction it is stored with the rest of it.
    /// One that no row refers to is not sent. It is deleted once the database has
    /// been opened twice without such a row, a day or more apart. It cannot be
    /// empty.
    public String add(byte[] content) throws IOException {
        return store.add(content);
    }

    /// The content of a file, or null when it is not on this device.
    public byte[] read(String reference) throws IOException {
        return store.read(reference);
    }

    /// Whether the content is on this device.
    public boolean isHere(String reference) throws IOException {
        return store.isHere(reference);
    }

    /// Answers the content of a file, from the server if it is not here; null
    /// when it cannot be had now: offline, or its device has not sent it yet.
    public void fetch(final String reference, final SuccessCallback<byte[]> done) {
        byte[] here = null;
        try {
            here = store.read(reference);
        } catch (IOException error) {
            Log.e(error);
            mend(reference);
        }
        if (here != null || SyncCodec.fileSize(reference) < 1) {
            tell(done, here);
            return;
        }
        List<SuccessCallback<byte[]>> callbacks = asked.get(reference);
        if (callbacks == null) {
            callbacks = new ArrayList<SuccessCallback<byte[]>>();
            asked.put(reference, callbacks);
        }
        callbacks.add(done);
        if (all && stops != sync.stops()) {
            // The others were to stop, and this goes on for the one that is asked for.
            all = false;
            error = EntitySync.STOPPED;
            errorCode = -1;
        }
        go(sync.stops());
    }

    /// A file that cannot be read any more is there again once the server gave it.
    private void mend(String reference) {
        try {
            store.forgetSent(reference);
        } catch (IOException failure) {
            Log.e(failure);
        }
    }

    private static void tell(final SuccessCallback<byte[]> done, final byte[] content) {
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                try {
                    done.onSucess(content);
                } catch (RuntimeException failure) {
                    Log.e(failure);
                }
            }
        });
    }

    /// Whether to read every file the rows on this device refer to, so that all
    /// are there offline. Off unless set.
    public void setDownloadAll(boolean downloadAll) {
        this.downloadAll = downloadAll;
        if (downloadAll) {
            sync.nudge();
        }
    }

    /// How many files of this device's rows are still to be sent. Those the server
    /// refused are not counted, and it does not have them either: see
    /// [#getRefused()].
    public int getPendingCount() throws IOException {
        return store.pending();
    }

    boolean isBusy() {
        return busy;
    }

    /// The references of the files that cannot be sent, oldest first. The server
    /// refused them and this device has the only copy, or a part of the file is
    /// missing on this device: then [#read(String)] fails, sending it again does
    /// not help, and the file can only be given up. [#getRefusal(String)] tells
    /// why.
    public List<String> getRefused() throws IOException {
        return store.refused();
    }

    /// Why a file cannot be sent, or null when it is not one of
    /// [#getRefused()]: in the server's words, or in English when it never got
    /// there because a part is missing.
    public String getRefusal(String reference) throws IOException {
        return store.reason(reference);
    }

    /// Sends a refused file again.
    public void retry(String reference) throws IOException {
        store.retry(reference);
        sync.statusChanged();
        sync.nudge();
    }

    /// Gives up on a refused file, which is not sent any more. This device can
    /// still read it as long as a row refers to it; no other device ever will.
    public void discard(String reference) throws IOException {
        store.discard(reference);
        sync.statusChanged();
    }

    // ------------------------------------------------------------- the lane

    /// Moves files until none is left. The rows were just exchanged, so what the
    /// server did not know before may be known now. `asked` is how many stops there
    /// were when that sync began: after another one nothing is sent.
    void run(List<SuccessCallback<Boolean>> done, int asked, boolean resting) {
        if (asked != sync.stops()) {
            sync.filesFailed(EntitySync.STOPPED, -1, false);
            for (SuccessCallback<Boolean> callback : done) {
                EntitySync.tell(callback, false);
            }
            return;
        }
        skip.clear();
        if (!all) {
            // One under way goes on counting, or a file that gets nowhere never ends.
            stalled.clear();
        }
        // Everything is tried again, so what failed before is no failure yet.
        error = null;
        errors = 0;
        // One under way that tries them goes on to.
        this.resting = resting && (!all || this.resting);
        all = true;
        waiting.addAll(done);
        go(asked);
    }

    private void go(int asked) {
        stops = asked;
        if (!busy) {
            busy = true;
            error = null;
            errors = 0;
            step();
        }
    }

    private void step() {
        if (stops != sync.stops()) {
            stopped(EntitySync.STOPPED, -1);
            return;
        }
        if (database.isInTransaction()) {
            EntitySync.later(new Runnable() {
                @Override
                public void run() {
                    step();
                }
            });
            return;
        }
        String first = asked.isEmpty() ? null : asked.keySet().iterator().next();
        try {
            if (first != null) {
                download(first);
                return;
            }
            if (!all) {
                idle();
                return;
            }
            Set<String> later = new HashSet<String>(skip);
            later.addAll(last);
            // What failed before comes after everything else, in both directions:
            // uploads that never work would keep every file from arriving.
            if (upload(later)) {
                return;
            }
            if (partly != null && !later.contains(partly)) {
                download(partly);
                return;
            }
            if (downloadNext(later) || !resting && (upload(skip) || downloadNext(skip))) {
                return;
            }
        } catch (IOException | RuntimeException error) {
            // Also of an entity's own code, as for the rows.
            Log.e(error);
            stopped(EntitySync.reason(error), -1);
            return;
        }
        idle();
    }

    /// Sends a part of a file that is not in `except`. False when there is none.
    private boolean upload(Set<String> except) {
        try {
            FileStore.Part part = store.nextUpload(except);
            if (part != null) {
                send(new Transfer(part.ref, part.start, part.content));
                return true;
            }
        } catch (IOException | RuntimeException failure) {
            // One that cannot be read does not keep others from arriving.
            Log.e(failure);
            failed(EntitySync.reason(failure), -1);
        }
        return false;
    }

    /// Asks for a file that is not in `except`. False when there is none.
    private boolean downloadNext(Set<String> except) throws IOException {
        String missing = downloadAll ? store.nextDownload(except) : null;
        if (missing != null) {
            download(missing);
        }
        return missing != null;
    }

    private void failed(String reason, int code) {
        error = reason;
        errorCode = code;
    }

    private void stopped(String reason, int code) {
        failed(reason, code);
        idle();
    }

    private void download(String reference) throws IOException {
        send(new Transfer(reference, store.have(reference), null));
    }

    private static void send(Transfer transfer) {
        NetworkManager.getInstance().addToQueue(transfer);
    }

    /// Nothing is under way any more.
    private void idle() {
        boolean pass = all;
        busy = false;
        all = false;
        partly = null;
        boolean good = error == null;
        for (String reference : new ArrayList<String>(asked.keySet())) {
            answer(reference, null);
        }
        if (!good) {
            // First, so that whoever is told can ask why.
            sync.filesFailed(error, errorCode, pass && stops == sync.stops());
        } else if (pass && resting && !last.isEmpty()) {
            sync.filesRest();
        } else if (pass) {
            last.clear();
            sync.filesDone();
        }
        List<SuccessCallback<Boolean>> told = waiting;
        waiting = new ArrayList<SuccessCallback<Boolean>>();
        for (SuccessCallback<Boolean> callback : told) {
            EntitySync.tell(callback, good);
        }
        sync.statusChanged();
    }

    private void answer(String reference, byte[] content) {
        List<SuccessCallback<byte[]>> callbacks = asked.remove(reference);
        if (callbacks != null) {
            for (SuccessCallback<byte[]> callback : callbacks) {
                tell(callback, content);
            }
        }
    }

    private void moved(final Transfer transfer) {
        if (database.isInTransaction()) {
            EntitySync.later(new Runnable() {
                @Override
                public void run() {
                    moved(transfer);
                }
            });
            return;
        }
        String reference = transfer.reference;
        try {
            if (transfer.code == 200) {
                last.remove(reference);
                if (transfer.content == null) {
                    received(reference, transfer.start, transfer.answer);
                } else {
                    sent(transfer, transfer.there);
                }
            } else if (transfer.unknown) {
                skip.add(reference);
                answer(reference, null);
            } else if (transfer.content != null && (transfer.code == 413 || transfer.code == 422)) {
                store.refuse(reference, transfer.reason);
                sync.statusChanged();
            } else {
                boolean unreachable = transfer.code == 0 || transfer.code == 401
                        || transfer.code == 409;
                if (!unreachable) {
                    errors++;
                }
                if (unreachable || errors >= ERRORS) {
                    // No other file would fare better.
                    last.add(reference);
                    stopped(transfer.reason, transfer.code);
                    return;
                }
                failed(transfer.reason, transfer.code);
                skip.add(reference);
                last.add(reference);
                answer(reference, null);
            }
        } catch (IOException | RuntimeException failure) {
            Log.e(failure);
            stopped(EntitySync.reason(failure), -1);
            return;
        }
        step();
    }

    private void sent(Transfer transfer, long there) throws IOException {
        String reference = transfer.reference;
        store.sent(reference, there);
        if (there <= transfer.start && there < SyncCodec.fileSize(reference)) {
            // Once is a server that let go of the file: it starts over.
            int times = stalled.containsKey(reference) ? stalled.get(reference).intValue() + 1 : 1;
            stalled.put(reference, Integer.valueOf(times));
            if (times >= RESTARTS) {
                skip.add(reference);
                last.add(reference);
                failed("The server does not keep what it is sent of a file", transfer.code);
            }
        }
        if (there == SyncCodec.fileSize(reference)) {
            sync.statusChanged();
        }
    }

    private void received(String reference, long start, byte[] part) throws IOException {
        if (!store.receive(reference, start, part)) {
            // It was dropped, and is read from the start at the next occasion.
            partly = null;
            skip.add(reference);
            last.add(reference);
            failed("A file did not arrive as it was sent", 200);
            answer(reference, null);
        } else if (!store.isHere(reference)) {
            partly = reference;
        } else {
            partly = null;
            if (asked.containsKey(reference)) {
                answer(reference, store.read(reference));
            }
            sync.statusChanged();
        }
    }

    /// One part, one way or the other.
    private final class Transfer extends ConnectionRequest {
        private final String reference;
        private final long start;
        /// What is sent, or null to read.
        private final byte[] content;
        private byte[] answer;
        /// How much of a file the server says it has.
        private long there;
        private int code;
        private String reason;
        /// Whether the sync server has nothing of the file, or knows no row for it.
        private boolean unknown;
        private boolean failed;
        /// Whether [#moved] has it. Used on the EDT.
        private boolean over;

        Transfer(String reference, long start, final byte[] content) {
            this.reference = reference;
            this.start = start;
            this.content = content;
            setUrl(url + "/file?at=" + start);
            // Not in the address, which ends up in logs: who has the reference has the
            // file, and the mark can tell who the user is.
            addRequestHeader(SyncCodec.FILE_HEADER, reference);
            addRequestHeader(SyncCodec.USER_HEADER, mark);
            setPost(content != null);
            setHttpMethod(content == null ? "GET" : "PUT");
            // It has the reason of a refusal.
            setReadResponseForErrors(true);
            setFailSilently(true);
            setReadTimeout(EntitySync.READ_TIMEOUT);
            // The content is as private as the rows, and kept with them.
            setCacheMode(CachingMode.OFF);
            setPriority(PRIORITY_LOW);
            addExceptionListener(new ActionListener<NetworkEvent>() {
                @Override
                public void actionPerformed(NetworkEvent event) {
                    end(0, "No connection: " + EntitySync.reason(event.getError()));
                }
            });
            if (content != null) {
                setContentType("application/octet-stream");
                setRequestBody(new Data() {
                    @Override
                    public void appendTo(OutputStream output) throws IOException {
                        output.write(content);
                    }
                    @Override
                    public long getSize() {
                        return content.length;
                    }
                });
            }
        }

        @Override
        protected void readResponse(InputStream input) throws IOException {
            answer = Util.readInputStream(input);
        }

        @Override
        protected void postResponse() {
            if (failed || over) {
                return;
            }
            over = true;
            if (code == 0) {
                read();
            } else {
                String words = answer == null || answer.length > WORDS ? "" : text(answer).trim();
                unknown = code == 404 && (SyncCodec.NO_FILE.equals(words) || SyncCodec.NO_ROW.equals(words));
                // A page of something in between is not for a person to read.
                String type = getResponseContentType();
                if (words.length() > 0 && type != null && type.startsWith("text/plain")) {
                    reason = words;
                }
            }
            moved(this);
        }

        /// Whether the sync server answered, and what. A network that wants a
        /// sign-in of its own answers every address with its page.
        private void read() {
            code = 200;
            if (content == null) {
                String type = getResponseContentType();
                if (answer == null || answer.length == 0 || type != null && !type.startsWith("application/octet-stream")) {
                    code = 0;
                }
            } else {
                try {
                    there = answer == null ? -1 : Long.parseLong(text(answer).trim());
                } catch (NumberFormatException error) {
                    there = -1;
                }
                if (there < 0 || there > SyncCodec.fileSize(reference)) {
                    code = 0;
                }
            }
            if (code == 0) {
                reason = "The address did not answer as a sync server: " + url;
            }
        }

        private String text(byte[] bytes) {
            return StringUtil.newString(bytes);
        }

        @Override
        protected void handleErrorResponseCode(int status, String message) {
            // The body follows, and postResponse.
            code = status;
            reason = "The server answered " + status + (message == null ? "" : " " + message);
        }

        /// See the request of [EntitySync].
        @Override
        public void kill() {
            super.kill();
            end(0, "The request was ended");
        }

        private void end(final int status, final String message) {
            failed = true;
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
                    if (over) {
                        return;
                    }
                    over = true;
                    if (code == 0) {
                        code = status; // NOPMD LateCallback - only while no status is known
                        reason = message; // NOPMD LateCallback - only while no status is known
                    }
                    moved(Transfer.this);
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
