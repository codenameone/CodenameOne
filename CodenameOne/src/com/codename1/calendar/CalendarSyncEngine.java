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
package com.codename1.calendar;

import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Opt-in local-first mutation queue. It deliberately does not own credentials
/// or silently schedule work; applications call `sync()` or connect it to a
/// platform background-work callback.
public final class CalendarSyncEngine {

    private static final String MUTATIONS = "mutations";

    private final CalendarSource source;

    private final CalendarCache cache;

    private Map<String, Object> state;

    private long nextId;

    private AsyncResource<CalendarSyncResult> syncInFlight;

    public CalendarSyncEngine(CalendarSource source, CalendarCache cache) throws CalendarException {
        if (source == null || cache == null) {
            throw new IllegalArgumentException("source and cache required");
        }
        this.source = source;
        this.cache = cache;
        state = cache.load(source.getId());
        if (!(state.get(MUTATIONS) instanceof List)) {
            state.put(MUTATIONS, new ArrayList<Object>());
        }
        // Seed above every persisted mutation id: reseeding from the clock
        // alone can mint duplicate ids after a restart (queue bursts advance
        // nextId past the clock) or after a clock rollback, and duplicate ids
        // break find()/resolveConflict and the cn1.mutationId dedup key.
        long seed = System.currentTimeMillis();
        String prefix = source.getId() + "-";
        for (Object value : mutations()) {
            Object id = ((Map<String, Object>) value).get("id");
            if (id instanceof String && ((String) id).startsWith(prefix)) {
                try {
                    long suffix = Long.parseLong(((String) id).substring(prefix.length()));
                    if (suffix >= seed) {
                        seed = suffix + 1;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        nextId = seed;
    }

    public synchronized String queueEventSave(CalendarEvent event, CalendarMutationScope scope) throws CalendarException {
        if (event == null) {
            throw new IllegalArgumentException("event required");
        }
        if (event.getCalendarId() == null) {
            throw new IllegalArgumentException("event calendarId required");
        }
        return queue("saveEvent", event.getCalendarId(), event.getId(), event.getVersion(), CalendarModelCodec.encodeEvent(event), scope);
    }

    public synchronized String queueEventDelete(String calendarId, String eventId, String version, CalendarMutationScope scope) throws CalendarException {
        if (calendarId == null) {
            throw new IllegalArgumentException("calendarId required");
        }
        if (eventId == null) {
            throw new IllegalArgumentException("eventId required");
        }
        return queue("deleteEvent", calendarId, eventId, version, null, scope);
    }

    public synchronized String queueTaskSave(CalendarTask task, CalendarMutationScope scope) throws CalendarException {
        if (task == null) {
            throw new IllegalArgumentException("task required");
        }
        if (task.getCalendarId() == null) {
            throw new IllegalArgumentException("task calendarId required");
        }
        return queue("saveTask", task.getCalendarId(), task.getId(), task.getVersion(), CalendarModelCodec.encodeTask(task), scope);
    }

    public synchronized String queueTaskDelete(String calendarId, String taskId, String version, CalendarMutationScope scope) throws CalendarException {
        if (calendarId == null) {
            throw new IllegalArgumentException("calendarId required");
        }
        if (taskId == null) {
            throw new IllegalArgumentException("taskId required");
        }
        return queue("deleteTask", calendarId, taskId, version, null, scope);
    }

    /// What is sent to create it says which mutation it is, so that one sent again,
    /// after its answer was lost, creates no second.
    private static void markNew(Map payload, String id) {
        Map providerData = (Map) payload.get("providerData");
        if (providerData == null) {
            providerData = new HashMap();
            payload.put("providerData", providerData);
        }
        providerData.put("cn1.mutationId", id);
    }

    private String queue(String type, String calendarId, String itemId, String version, Map<String, Object> payload, CalendarMutationScope scope) throws CalendarException {
        String id = source.getId() + "-" + (++nextId);
        Map<String, Object> mutation = new HashMap<String, Object>();
        mutation.put("id", id);
        mutation.put("type", type);
        mutation.put("calendarId", calendarId);
        mutation.put("itemId", itemId);
        mutation.put("version", version);
        mutation.put("payload", payload);
        if (payload != null && itemId == null) {
            markNew(payload, id);
        }
        mutation.put("scope", (scope == null ? CalendarMutationScope.ALL : scope).name());
        mutations().add(mutation);
        persist();
        return id;
    }

    public synchronized int getPendingCount() {
        return mutations().size();
    }

    public synchronized AsyncResource<CalendarSyncResult> sync() {
        if (syncInFlight != null) {
            return syncInFlight;
        }
        final AsyncResource<CalendarSyncResult> out = new AsyncResource<CalendarSyncResult>();
        syncInFlight = out;
        out.ready(new SuccessCallback<CalendarSyncResult>() {
            @Override
            public void onSucess(CalendarSyncResult value) {
                clearSync(out);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable error) {
                clearSync(out);
            }
        });
        final CalendarSyncResult result = new CalendarSyncResult();
        syncNext(out, result);
        return out;
    }

    private synchronized void clearSync(AsyncResource<CalendarSyncResult> completed) {
        if (syncInFlight == completed) { //NOPMD CompareObjectsWithEquals
            syncInFlight = null;
        }
    }

    private void syncNext(final AsyncResource<CalendarSyncResult> out, final CalendarSyncResult result) {
        final Map<String, Object> mutation;
        synchronized (this) {
            mutation = firstRunnableMutation();
            if (mutation == null) {
                result.setRemaining(mutations().size());
                out.complete(result);
                return;
            }
        }
        AsyncResource operation = execute(mutation);
        operation.ready(new SuccessCallback<Object>() {

            @Override
            public void onSucess(Object value) {
                applied(mutation, out, result);
            }
        }).except(new SuccessCallback<Throwable>() {

            @Override
            public void onSucess(Throwable error) {
                CalendarError reason = error instanceof CalendarException ? ((CalendarException) error).getError() : null;
                if (reason == CalendarError.NOT_FOUND && string(mutation, "type").startsWith("delete")) {
                    // Somebody else was first.
                    applied(mutation, out, result);
                    return;
                }
                if (reason == CalendarError.CONFLICT || reason == CalendarError.NOT_FOUND) {
                    // What was to be saved is gone there, which is a conflict too. As
                    // a failure it would stay in front of all that is still to be sent.
                    loadConflict(mutation, out, result);
                    return;
                }
                result.setRemaining(getPendingCount());
                out.error(error);
            }
        });
    }

    private AsyncResource execute(Map<String, Object> m) {
        String type = string(m, "type");
        String cal = string(m, "calendarId");
        String item = string(m, "itemId");
        String version = string(m, "version");
        CalendarMutationScope scope;
        try {
            scope = CalendarMutationScope.valueOf(string(m, "scope"));
        } catch (Exception e) {
            scope = CalendarMutationScope.ALL;
        }
        if ("saveEvent".equals(type)) {
            return source.saveEvent(CalendarModelCodec.decodeEvent((Map) m.get("payload")), scope);
        }
        if ("deleteEvent".equals(type)) {
            return source.deleteEvent(cal, item, scope, version);
        }
        if ("saveTask".equals(type)) {
            return source.saveTask(CalendarModelCodec.decodeTask((Map) m.get("payload")), scope);
        }
        if ("deleteTask".equals(type)) {
            return source.deleteTask(cal, item, scope, version);
        }
        return CalendarSource.unsupported("Unknown offline mutation");
    }

    private void applied(Map<String, Object> mutation, AsyncResource<CalendarSyncResult> out, CalendarSyncResult result) {
        synchronized (this) {
            mutations().remove(mutation);
            result.applied();
            try {
                persist();
            } catch (CalendarException ex) {
                out.error(ex);
                return;
            }
        }
        syncNext(out, result);
    }

    /// Leaves it to the application what becomes of a mutation, and goes on with the next.
    private void pause(Map<String, Object> mutation, Map<String, Object> remote, AsyncResource<CalendarSyncResult> out,
            CalendarSyncResult result) {
        synchronized (this) {
            mutation.put("paused", Boolean.TRUE);
            mutation.put("remote", remote);
            try {
                persist();
            } catch (CalendarException ex) {
                // Nobody hears of the conflict, so the next sync has to find it again.
                mutation.remove("paused");
                mutation.remove("remote");
                out.error(ex);
                return;
            }
        }
        result.addConflict(new CalendarConflict(string(mutation, "id"), (Map) mutation.get("payload"), remote));
        syncNext(out, result);
    }

    private void loadConflict(final Map<String, Object> mutation, final AsyncResource<CalendarSyncResult> out, final CalendarSyncResult result) {
        if (string(mutation, "itemId") == null) {
            // It was to be created, and what is gone is the calendar.
            pause(mutation, null, out, result);
            return;
        }
        String type = string(mutation, "type");
        AsyncResource remote = type.indexOf("Event") >= 0 ? source.getEvent(string(mutation, "calendarId"), string(mutation, "itemId")) : source.getTask(string(mutation, "calendarId"), string(mutation, "itemId"));
        remote.ready(new SuccessCallback<Object>() {

            @Override
            public void onSucess(Object value) {
                Map<String, Object> remoteMap = value instanceof CalendarEvent ? CalendarModelCodec.encodeEvent((CalendarEvent) value) : value instanceof CalendarTask ? CalendarModelCodec.encodeTask((CalendarTask) value) : null;
                pause(mutation, remoteMap, out, result);
            }
        }).except(new SuccessCallback<Throwable>() {

            @Override
            public void onSucess(Throwable error) {
                if (error instanceof CalendarException
                        && ((CalendarException) error).getError() == CalendarError.NOT_FOUND) {
                    pause(mutation, null, out, result);
                    return;
                }
                out.error(error);
            }
        });
    }

    public synchronized void resolveConflict(String mutationId, CalendarConflict.Resolution resolution, Map<String, Object> merged) throws CalendarException {
        Map<String, Object> found = find(mutationId);
        if (found == null) {
            throw new CalendarException(CalendarError.NOT_FOUND, "Conflict not found");
        }
        if (resolution == CalendarConflict.Resolution.KEEP_REMOTE) {
            mutations().remove(found);
        } else {
            Map remote = (Map) found.get("remote");
            if (remote == null && string(found, "type").startsWith("delete")) {
                mutations().remove(found);
                persist();
                return;
            }
            if (resolution == CalendarConflict.Resolution.MERGED) {
                if (merged == null) {
                    throw new IllegalArgumentException("merged value required");
                }
                found.put("payload", merged);
            }
            if (remote != null) {
                found.put("version", remote.get("version"));
                Map payload = (Map) found.get("payload");
                if (payload != null) {
                    payload.put("version", remote.get("version"));
                }
            } else {
                found.put("itemId", null);
                found.put("version", null);
                Map payload = (Map) found.get("payload");
                if (payload != null) {
                    payload.put("id", null);
                    payload.put("version", null);
                    markNew(payload, mutationId);
                }
            }
            found.remove("paused");
            found.remove("remote");
        }
        persist();
    }

    private Map<String, Object> firstRunnableMutation() {
        Set<String> blocked = new HashSet<String>();
        for (Object value : mutations()) {
            Map<String, Object> m = (Map<String, Object>) value;
            String key = mutationKey(m);
            if (Boolean.TRUE.equals(m.get("paused"))) {
                blocked.add(key);
                continue;
            }
            if (!blocked.contains(key)) {
                return m;
            }
        }
        return null;
    }

    private static String mutationKey(Map<String, Object> mutation) {
        Object item = mutation.get("itemId");
        return String.valueOf(mutation.get("calendarId")) + "\n"
                + (item == null ? String.valueOf(mutation.get("id")) : String.valueOf(item));
    }

    private Map<String, Object> find(String id) {
        for (Object value : mutations()) {
            Map<String, Object> m = (Map<String, Object>) value;
            if (id.equals(m.get("id"))) {
                return m;
            }
        }
        return null;
    }

    private List<Object> mutations() {
        return (List<Object>) state.get(MUTATIONS);
    }

    private void persist() throws CalendarException {
        cache.store(source.getId(), state);
    }

    private static String string(Map m, String k) {
        Object v = m.get(k);
        return v == null ? null : String.valueOf(v);
    }
}
