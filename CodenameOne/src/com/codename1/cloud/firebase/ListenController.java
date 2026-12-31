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
package com.codename1.cloud.firebase;

import com.codename1.cloud.CloudHttpTransport;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.util.StringUtil;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;

/// Drives one snapshot listener: the Firestore `Listen` protocol over
/// WebChannel, with an automatic fall back to polling.
///
/// States:
///
/// - `CHANNEL`: a handshake succeeded and back channel requests are open.
///   Each one returns after a frame (`CI=1`, the buffered proxy mode), so it
///   works on ports that deliver a response body only once complete.
/// - `POLLING`: the channel failed, stalled or was refused. The listener reads
///   the document or runs the query every `pollInterval` and diffs by update
///   time, while it retries the channel with exponential backoff.
///
/// The [SnapshotListener] sees the same callbacks in both states.
final class ListenController implements ListenerRegistration {
    static final int TARGET_ID = 1;

    /// Timer seam so tests can advance time by hand.
    interface Scheduler {
        Object schedule(Runnable r, int delayMs);

        void cancel(Object handle);
    }

    static final class TimerScheduler implements Scheduler {
        @Override
        public Object schedule(final Runnable r, int delayMs) {
            return CN.setTimeout(delayMs, new EdtRunnable(r));
        }

        @Override
        public void cancel(Object handle) {
            if (handle instanceof Timer) {
                ((Timer) handle).cancel();
            }
        }
    }

    static final class EdtRunnable implements Runnable {
        private final Runnable r;

        EdtRunnable(Runnable r) {
            this.r = r;
        }

        @Override
        public void run() {
            CN.callSerially(r);
        }
    }

    private final Firestore db;
    private final String docPath;
    private final Query query;
    private final SnapshotListener listener;
    private Scheduler scheduler = new TimerScheduler();

    private int pollInterval = 10000;
    private int stallTimeout = 70000;
    private int initialBackoff = 2000;
    private int maxBackoff = 60000;

    private boolean live;
    private boolean stopped;
    private boolean polling;
    private int backoff;
    private int generation;
    private int rid;
    private String sid;
    private String sessionId;
    private WebChannelParser parser;
    private boolean current;
    private boolean dirty;
    private boolean delivered;
    private Object stallTimer;
    private Object pollTimer;
    private Object retryTimer;
    private final Map<String, DocumentSnapshot> state = new LinkedHashMap<String, DocumentSnapshot>();
    private Map<String, DocumentSnapshot> lastDelivered = new LinkedHashMap<String, DocumentSnapshot>();

    ListenController(Firestore db, String docPath, Query query, SnapshotListener listener) {
        this.db = db;
        this.docPath = docPath;
        this.query = query;
        this.listener = listener;
        this.backoff = initialBackoff;
    }

    void setScheduler(Scheduler s) {
        this.scheduler = s;
    }

    void setTimings(int pollInterval, int stallTimeout, int initialBackoff, int maxBackoff) {
        this.pollInterval = pollInterval;
        this.stallTimeout = stallTimeout;
        this.initialBackoff = initialBackoff;
        this.maxBackoff = maxBackoff;
        this.backoff = initialBackoff;
    }

    boolean isPolling() {
        return polling;
    }

    int getBackoff() {
        return backoff;
    }

    void start() {
        openChannel();
    }

    @Override
    public void remove() {
        stopped = true;
        generation++;
        cancelAll();
        live = false;
        polling = false;
    }

    @Override
    public boolean isLive() {
        return live;
    }

    private void cancelAll() {
        cancel(stallTimer);
        cancel(pollTimer);
        cancel(retryTimer);
        stallTimer = null;
        pollTimer = null;
        retryTimer = null;
    }

    private void cancel(Object o) {
        if (o != null) {
            scheduler.cancel(o);
        }
    }

    // ---- channel ----------------------------------------------------------

    String channelUrl(String extra) {
        StringBuilder sb = new StringBuilder(db.getBaseUrl());
        sb.append("/google.firestore.v1.Firestore/Listen/channel?database=")
                .append(Util.encodeUriComponent(db.getDatabaseName()))
                .append("&VER=8");
        sb.append(extra);
        String token = db.getTokenProvider() == null ? null : db.getTokenProvider().getIdToken();
        StringBuilder h = new StringBuilder();
        h.append("google-cloud-resource-prefix:").append(db.getDatabaseName()).append("\r\n");
        h.append("Content-Type:text/plain\r\n");
        if (token != null) {
            h.append("Authorization:Bearer ").append(token).append("\r\n");
        }
        // The ID token travels in the URL ($httpHeaders), as the Firebase JS
        // SDK sends it: WebChannel's GET back channel cannot carry headers.
        // Nothing here logs this URL; keep it that way.
        sb.append("&%24httpHeaders=").append(Util.encodeUriComponent(h.toString()));
        if (db.getApiKey() != null) {
            sb.append("&key=").append(Util.encodeUriComponent(db.getApiKey()));
        }
        sb.append("&t=1");
        return sb.toString();
    }

    String addTargetJson() {
        Map<String, Object> target = new LinkedHashMap<String, Object>();
        if (query != null) {
            Map<String, Object> q = new LinkedHashMap<String, Object>();
            q.put("parent", db.getDocumentsRoot());
            q.put("structuredQuery", query.toStructuredQuery());
            target.put("query", q);
        } else {
            List<Object> names = new ArrayList<Object>();
            names.add(db.getDocumentsRoot() + "/" + docPath);
            Map<String, Object> d = new LinkedHashMap<String, Object>();
            d.put("documents", names);
            target.put("documents", d);
        }
        target.put("targetId", Integer.valueOf(TARGET_ID));
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("database", db.getDatabaseName());
        req.put("addTarget", target);
        return JSONParser.toJson(req);
    }

    private void openChannel() {
        if (stopped) {
            return;
        }
        final int gen = ++generation;
        parser = new WebChannelParser();
        sid = null;
        sessionId = null;
        current = false;
        state.clear();
        String url = channelUrl("&RID=" + (++rid) + "&CVER=22&X-HTTP-Session-Id=gsessionid");
        String body = "count=1&ofs=0&req0___data__=" + Util.encodeUriComponent(addTargetJson());
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        db.getTransport().send("POST", url, headers, StringUtil.getBytes(body), new CloudHttpTransport.Handler() {
            @Override
            public void onResponse(int status, byte[] textBytes, Map<String, String> respHeaders) {
                String text = textBytes == null ? "" : StringUtil.newString(textBytes);
                if (gen != generation) {
                    return;
                }
                if (status != 200) {
                    channelFailed(new FirestoreException(status, text));
                    return;
                }
                sessionId = respHeaders == null ? null : respHeaders.get("x-http-session-id");
                if (!handleFrames(text) || sid == null) {
                    channelFailed(new FirestoreException(status, "WebChannel handshake without a session"));
                    return;
                }
                live = true;
                stopPolling();
                // The backoff is not reset here: a server that accepts the
                // handshake and then fails every back channel would otherwise
                // be retried at the initial delay forever. It resets once the
                // back channel delivers (see backChannel and CURRENT).
                backChannel(gen);
            }
        });
    }

    private void backChannel(final int gen) {
        if (stopped || gen != generation) {
            return;
        }
        String extra = "&RID=rpc&SID=" + Util.encodeUriComponent(sid)
                + "&AID=" + parser.getLastArrayId() + "&CI=1&TYPE=xmlhttp";
        if (sessionId != null) {
            extra = "&gsessionid=" + Util.encodeUriComponent(sessionId) + extra;
        }
        parser.resetBuffer();
        final long aidBefore = parser.getLastArrayId();
        cancel(stallTimer);
        stallTimer = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                if (gen == generation && !stopped) {
                    channelFailed(new FirestoreException(0, "WebChannel stalled"));
                }
            }
        }, stallTimeout);
        db.getTransport().send("GET", channelUrl(extra), new LinkedHashMap<String, String>(), null,
                new CloudHttpTransport.Handler() {
                    @Override
                    public void onResponse(int status, byte[] textBytes, Map<String, String> respHeaders) {
                        String text = textBytes == null ? "" : StringUtil.newString(textBytes);
                        if (gen != generation || stopped) {
                            return;
                        }
                        cancel(stallTimer);
                        stallTimer = null;
                        if (status != 200 || !handleFrames(text)) {
                            channelFailed(new FirestoreException(status, text));
                            return;
                        }
                        if (parser.getLastArrayId() > aidBefore) {
                            backoff = initialBackoff;
                        }
                        backChannel(gen);
                    }
                });
    }

    /// Processes response text. Returns false when the session ended or the
    /// framing is broken.
    boolean handleFrames(String text) {
        List<WebChannelParser.Entry> entries;
        try {
            entries = parser.feed(text);
        } catch (RuntimeException err) {
            // Broken framing or JSON of any kind fails the channel, which
            // then retries with backoff; nothing escapes to the transport.
            return false;
        }
        for (WebChannelParser.Entry e : entries) {
            String control = e.getControl();
            if ("c".equals(control)) {
                List p = e.getPayload();
                if (p.size() > 1 && p.get(1) != null) {
                    sid = String.valueOf(p.get(1));
                }
            } else if ("stop".equals(control) || "close".equals(control)) {
                return false;
            } else if (e.getMessage() != null) {
                if (!handleListenResponse(e.getMessage())) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean handleListenResponse(Map msg) {
        Object dc = msg.get("documentChange");
        if (dc instanceof Map) {
            Object doc = ((Map) dc).get("document");
            if (doc instanceof Map) {
                DocumentSnapshot s = DocumentSnapshot.fromJson((Map) doc);
                List removed = asList(((Map) dc).get("removedTargetIds"));
                if (removed.isEmpty()) {
                    state.put(s.getName(), s);
                } else {
                    state.remove(s.getName());
                }
                dirty = true;
            }
        }
        Object dd = msg.get("documentDelete");
        if (dd == null) {
            dd = msg.get("documentRemove");
        }
        if (dd instanceof Map) {
            Object name = ((Map) dd).get("document");
            if (name != null) {
                state.remove(String.valueOf(name));
                dirty = true;
            }
        }
        Object tc = msg.get("targetChange");
        if (tc instanceof Map) {
            Object type = ((Map) tc).get("targetChangeType");
            if ("REMOVE".equals(type)) {
                return false;
            }
            if ("RESET".equals(type)) {
                state.clear();
                current = false;
                dirty = true;
            } else if ("CURRENT".equals(type)) {
                current = true;
                backoff = initialBackoff;
                dirty = true;
            } else if (current && (type == null || "NO_CHANGE".equals(type))
                    && asList(((Map) tc).get("targetIds")).isEmpty() && (dirty || !delivered)) {
                deliver(new ArrayList<DocumentSnapshot>(state.values()), false);
            }
        }
        return true;
    }

    private static List asList(Object o) {
        return o instanceof List ? (List) o : new ArrayList();
    }

    private void channelFailed(Throwable err) {
        if (stopped) {
            return;
        }
        generation++;
        live = false;
        cancel(stallTimer);
        stallTimer = null;
        listener.onError(err);
        startPolling();
        cancel(retryTimer);
        final int delay = backoff;
        backoff = Math.min(maxBackoff, backoff * 2);
        retryTimer = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                retryTimer = null; // NOPMD LateCallback - openChannel() starts a generation, which drops the one before
                openChannel();
            }
        }, delay);
    }

    // ---- polling ----------------------------------------------------------

    private void startPolling() {
        if (polling || stopped) {
            return;
        }
        polling = true;
        poll();
    }

    private void stopPolling() {
        polling = false;
        cancel(pollTimer);
        pollTimer = null;
    }

    private void poll() {
        if (!polling || stopped) {
            return;
        }
        if (query != null) {
            db.runQuery(query).ready(new SuccessCallback<List<DocumentSnapshot>>() {
                @Override
                public void onSucess(List<DocumentSnapshot> docs) {
                    pollResult(docs);
                }
            }).except(new PollError());
        } else {
            db.get(docPath).ready(new SuccessCallback<DocumentSnapshot>() {
                @Override
                public void onSucess(DocumentSnapshot d) {
                    List<DocumentSnapshot> l = new ArrayList<DocumentSnapshot>();
                    if (d.exists()) {
                        l.add(d);
                    }
                    pollResult(l);
                }
            }).except(new PollError());
        }
    }

    private final class PollError implements SuccessCallback<Throwable> {
        @Override
        public void onSucess(Throwable t) {
            if (polling && !stopped) {
                listener.onError(t);
                schedulePoll();
            }
        }
    }

    void pollResult(List<DocumentSnapshot> docs) {
        if (!polling || stopped) {
            return;
        }
        deliver(docs, true);
        schedulePoll();
    }

    private void schedulePoll() {
        cancel(pollTimer);
        pollTimer = scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                pollTimer = null; // NOPMD LateCallback - one that comes too late polls once more, and no harm
                poll();
            }
        }, pollInterval);
    }

    private void deliver(List<DocumentSnapshot> docs, boolean fromPolling) {
        dirty = false;
        List<DocumentSnapshot> view = docs;
        if (query == null && docs.isEmpty()) {
            view = new ArrayList<DocumentSnapshot>();
            view.add(new DocumentSnapshot(db.getDocumentsRoot() + "/" + docPath, null, null, null));
        }
        QuerySnapshot snap = QuerySnapshot.diff(lastDelivered, docs, fromPolling);
        if (delivered && snap.hasNoChanges()) {
            return;
        }
        delivered = true;
        Map<String, DocumentSnapshot> next = new LinkedHashMap<String, DocumentSnapshot>();
        for (DocumentSnapshot e : docs) {
            next.put(e.getName(), e);
        }
        lastDelivered = next;
        if (view != docs) { //NOPMD CompareObjectsWithEquals
            snap = new QuerySnapshot(view, snap.getAdded(), snap.getModified(), snap.getRemoved(), fromPolling);
        }
        listener.onSnapshot(snap);
    }
}
