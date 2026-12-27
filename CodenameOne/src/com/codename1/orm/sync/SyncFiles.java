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
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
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
/// class Photo {
///     String id;
///     String image;   // @SyncedFile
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
    private static final int BUSY_DELAY = 30;
    /// How long a file no row refers to is kept, in milliseconds.
    static final long UNUSED = 24L * 60 * 60 * 1000;

    private final EntitySync sync;
    private final Database database;
    private final FileStore store;
    private final String url;
    private final Map<String, List<SuccessCallback<byte[]>>> asked =
            new LinkedHashMap<String, List<SuccessCallback<byte[]>>>();
    /// What the server did not take or have since the last sync.
    private final Set<String> skip = new HashSet<String>();
    private List<SuccessCallback<Boolean>> waiting = new ArrayList<SuccessCallback<Boolean>>();
    private String stalled;
    private boolean downloadAll;
    private boolean busy;

    SyncFiles(EntitySync sync, Database database, FileStore store, String url) {
        this.sync = sync;
        this.database = database;
        this.store = store;
        this.url = url;
    }

    /// Stores a file on this device and answers its reference, for a
    /// `@SyncedFile` field. In a transaction it is stored with the rest of it.
    /// One that no row refers to is not sent, and is deleted after a day.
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
        if (!busy) {
            busy = true;
            step();
        }
    }

    private static void tell(final SuccessCallback<byte[]> done, final byte[] content) {
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                done.onSucess(content);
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

    /// How many files of this device's rows the server does not have yet.
    public int getPendingCount() throws IOException {
        return store.pending();
    }

    /// Why the server will not take a file, or null when it did not refuse it.
    public String getRefusal(String reference) throws IOException {
        return store.reason(reference);
    }

    /// Sends a refused file again.
    public void retry(String reference) throws IOException {
        store.retry(reference);
        sync.nudge();
    }

    // ------------------------------------------------------------- the lane

    /// Moves files until none is left. The rows were just exchanged, so what the
    /// server did not know before may be known now.
    void run(List<SuccessCallback<Boolean>> done) {
        skip.clear();
        waiting.addAll(done);
        if (!busy) {
            busy = true;
            step();
        }
    }

    private void step() {
        if (database.isInTransaction()) {
            CN.setTimeout(BUSY_DELAY, new Runnable() {
                @Override
                public void run() {
                    step();
                }
            });
            return;
        }
        try {
            if (!asked.isEmpty()) {
                download(asked.keySet().iterator().next());
                return;
            }
            FileStore.Part part = store.nextUpload(skip);
            if (part != null) {
                send(new Transfer(part.ref, part.start, part.content));
                return;
            }
            String missing = downloadAll ? store.nextDownload(skip) : null;
            if (missing != null) {
                download(missing);
                return;
            }
        } catch (IOException error) {
            Log.e(error);
            idle(false);
            return;
        }
        idle(true);
    }

    private void download(String reference) throws IOException {
        send(new Transfer(reference, store.have(reference), null));
    }

    private static void send(Transfer transfer) {
        NetworkManager.getInstance().addToQueue(transfer);
    }

    /// Nothing is under way any more.
    private void idle(boolean good) {
        busy = false;
        for (String reference : new ArrayList<String>(asked.keySet())) {
            answer(reference, null);
        }
        List<SuccessCallback<Boolean>> told = waiting;
        waiting = new ArrayList<SuccessCallback<Boolean>>();
        for (SuccessCallback<Boolean> callback : told) {
            callback.onSucess(Boolean.valueOf(good));
        }
        if (!good) {
            sync.filesFailed();
        }
        sync.statusChanged();
    }

    private void answer(String reference, byte[] content) {
        List<SuccessCallback<byte[]>> callbacks = asked.remove(reference);
        if (callbacks != null) {
            for (SuccessCallback<byte[]> callback : callbacks) {
                callback.onSucess(content);
            }
        }
    }

    private void moved(final Transfer transfer) {
        if (database.isInTransaction()) {
            CN.setTimeout(BUSY_DELAY, new Runnable() {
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
                if (transfer.content == null) {
                    received(reference, transfer.answer);
                } else {
                    long there = Long.parseLong(new String(transfer.answer, "UTF-8").trim());
                    store.sent(reference, there);
                    if (there > transfer.start) {
                        stalled = null;
                    } else if (reference.equals(stalled)) {
                        skip.add(reference);
                    } else {
                        // Once is a server that let go of the file: it starts over.
                        stalled = reference;
                    }
                    if (there == SyncCodec.fileSize(reference)) {
                        sync.statusChanged();
                    }
                }
            } else if (transfer.code == 404) {
                skip.add(reference);
                answer(reference, null);
            } else if (transfer.content != null && (transfer.code == 413 || transfer.code == 422)) {
                store.refuse(reference, transfer.reason);
                sync.statusChanged();
            } else {
                idle(false);
                return;
            }
        } catch (IOException error) {
            Log.e(error);
            idle(false);
            return;
        } catch (NumberFormatException error) {
            // Something other than the sync server answered.
            idle(false);
            return;
        }
        step();
    }

    private void received(String reference, byte[] part) throws IOException {
        if (!store.receive(reference, part)) {
            // It was dropped, and is read from the start at the next occasion.
            skip.add(reference);
            answer(reference, null);
        } else if (store.isHere(reference)) {
            answer(reference, store.read(reference));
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
        private int code;
        private String reason;
        private boolean failed;

        Transfer(String reference, long start, final byte[] content) {
            this.reference = reference;
            this.start = start;
            this.content = content;
            setUrl(url + "/file?ref=" + reference + "&at=" + start);
            setPost(content != null);
            setHttpMethod(content == null ? "GET" : "PUT");
            setDuplicateSupported(true);
            setReadResponseForErrors(false);
            setFailSilently(true);
            setPriority(PRIORITY_LOW);
            addExceptionListener(new ActionListener<NetworkEvent>() {
                @Override
                public void actionPerformed(NetworkEvent event) {
                    failed(0, "No connection: " + event.getError().getMessage());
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
            if (!failed) {
                code = answer == null ? 0 : 200;
                moved(this);
            }
        }

        @Override
        protected void handleErrorResponseCode(int code, String message) {
            failed(code, "The server answered " + code + (message == null ? "" : " " + message));
        }

        private void failed(int status, String message) {
            failed = true;
            code = status;
            reason = message;
            CN.callSerially(new Runnable() {
                @Override
                public void run() {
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
