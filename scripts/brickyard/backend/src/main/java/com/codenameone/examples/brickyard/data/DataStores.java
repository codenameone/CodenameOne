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
package com.codenameone.examples.brickyard.data;

import com.codename1.appkit.server.Text;
import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.brickyard.Access;
import com.codenameone.examples.brickyard.Clock;
import com.codenameone.examples.brickyard.Ids;
import com.codenameone.examples.brickyard.api.DataValueDto;
import com.codenameone.examples.brickyard.domain.DataStoreEntry;
import com.codenameone.examples.brickyard.experience.Experiences;
import com.codenameone.examples.brickyard.repository.DataStoreEntryRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// An experience's data stores: named stores, each split into scopes, each a
/// map of keys to JSON values. The game server's `Engine.Host` reaches these
/// through `dataGet`, `dataSet` and `dataList`, which is why the methods take
/// the same three names.
@Component
public class DataStores {
    /// The largest value a key may hold, in UTF-8 bytes.
    /// The most keys one list page answers. A store can hold far more; the
    /// rest are reached by passing the last key of a page as the next cursor.
    public static final int LIST_LIMIT = 1000;

    public static final int MAX_VALUE_BYTES = 4 * 1024 * 1024;

    /// One monitor per key. Read-modify-write (increment, the revision bump,
    /// the first insert) was unguarded, so two servers incrementing one key
    /// lost an update or inserted the key twice. This serializes writers in
    /// this process; the transaction commits after the monitor is released,
    /// so a write racing that commit still re-reads inside its own lock.
    /// Striped rather than one per key: a map keyed by every key ever
    /// written grew forever. Two keys sharing a stripe only serialize.
    private static final Object[] LOCKS = new Object[256];

    static {
        for (int i = 0; i < LOCKS.length; i++) {
            LOCKS[i] = new Object();
        }
    }

    private final DataStoreEntryRepository entries;
    private final Experiences experiences;

    public DataStores(DataStoreEntryRepository entries, Experiences experiences) {
        this.entries = entries;
        this.experiences = experiences;
    }

    @Transactional(readOnly = true)
    public DataValueDto get(String experienceId, String store, String scope, String key) {
        guard(experienceId);
        DataStoreEntry d = find(experienceId, store, scope, key);
        if (d == null) {
            throw new ResponseStatusException(404, "No such key");
        }
        return toDto(d);
    }

    @Transactional(rollbackFor = IOException.class)
    public DataValueDto set(String experienceId, String store, String scope, String key, String json)
            throws IOException {
        guard(experienceId);
        check(json);
        synchronized (lock(experienceId, store, scope, key)) {
            return write(experienceId, store, scope, key, json);
        }
    }

    /// Adds `delta` to a numeric value, starting from 0 for a key never written.
    @Transactional(rollbackFor = IOException.class)
    public DataValueDto increment(String experienceId, String store, String scope, String key, long delta)
            throws IOException {
        guard(experienceId);
        synchronized (lock(experienceId, store, scope, key)) {
            DataStoreEntry d = find(experienceId, store, scope, key);
            long current = 0;
            if (d != null) {
                Object value = Json.parse(d.getJsonValue());
                // IncrementAsync works on integers only, as Roblox's does;
                // longValue() silently truncated 1.5 and wrapped huge doubles.
                if (!(value instanceof Number) || !isInteger((Number) value)) {
                    throw new ResponseStatusException(409, "That key does not hold an integer");
                }
                current = ((Number) value).longValue();
            }
            long next;
            try {
                next = Math.addExact(current, delta);
            } catch (ArithmeticException overflow) {
                throw new ResponseStatusException(400, "The increment overflows");
            }
            return write(experienceId, store, scope, key, Long.toString(next));
        }
    }

    static boolean isInteger(Number n) {
        if (n instanceof Double || n instanceof Float) {
            double v = n.doubleValue();
            return v == Math.rint(v) && Math.abs(v) <= 9007199254740992.0; // 2^53, exact in a double
        }
        return true;
    }

    private static Object lock(String experienceId, String store, String scope, String key) {
        String k = experienceId + '\u0000' + store + '\u0000' + scope + '\u0000' + key;
        return LOCKS[(k.hashCode() & 0x7fffffff) % LOCKS.length];
    }

    /// Every key of the store, for `Engine.Host.dataList` (ListKeysAsync and
    /// GetSortedAsync promise the whole store): page by page with the keyset
    /// cursor, so a store past `LIST_LIMIT` is not cut short. A screen shows one
    /// page through the five-argument overload instead.
    @Transactional(readOnly = true)
    public List<DataValueDto> list(String experienceId, String store, String scope) {
        List<DataValueDto> all = new ArrayList<DataValueDto>();
        String after = null;
        while (true) {
            List<DataValueDto> page = list(experienceId, store, scope, after, LIST_LIMIT);
            all.addAll(page);
            if (page.size() < LIST_LIMIT) {
                return all;
            }
            after = page.get(page.size() - 1).key();
        }
    }

    /// One page in key order after the cursor `after` (null or empty for the
    /// first page). Keyset, not offset: the next cursor is the last key
    /// returned, so every key is reachable however large the store grows,
    /// and a page shorter than `limit` is the end.
    @Transactional(readOnly = true)
    public List<DataValueDto> list(String experienceId, String store, String scope, String after, int limit) {
        guard(experienceId);
        String s = name(store, 64, "the store name");
        String c = name(scope, 64, "the scope");
        PageRequest page = new PageRequest(0, limit <= 0 || limit > LIST_LIMIT ? LIST_LIMIT : limit);
        List<DataStoreEntry> rows = after == null || after.isEmpty()
                ? entries.list(experienceId, s, c, page)
                : entries.listAfter(experienceId, s, c, after, page);
        List<DataValueDto> out = new ArrayList<DataValueDto>();
        for (DataStoreEntry d : rows) {
            out.add(toDto(d));
        }
        return out;
    }

    private DataValueDto write(String experienceId, String store, String scope, String key, String json)
            throws IOException {
        DataStoreEntry d = find(experienceId, store, scope, key);
        if (d == null) {
            d = new DataStoreEntry();
            d.setId(Ids.next());
            d.setExperienceId(experienceId);
            d.setStoreName(store);
            d.setScope(scope);
            d.setEntryKey(key);
            d.setJsonValue(json);
            d.setRevision(1);
            d.setUpdatedAt(Clock.now());
            entries.insert(d);
        } else {
            d.setJsonValue(json);
            d.setRevision(d.getRevision() + 1);
            d.setUpdatedAt(Clock.now());
            entries.save(d);
        }
        return toDto(d);
    }

    private DataStoreEntry find(String experienceId, String store, String scope, String key) {
        List<DataStoreEntry> found = entries.find(experienceId, name(store, 64, "the store name"),
                name(scope, 64, "the scope"), name(key, 128, "the key"));
        return found.isEmpty() ? null : found.get(0);
    }

    private void guard(String experienceId) {
        Access.requireEngineOrOwner(experiences.find(experienceId));
    }

    /// A value must be JSON and at most [#MAX_VALUE_BYTES] long.
    static void check(String json) throws IOException {
        if (json == null) {
            throw new ResponseStatusException(400, "There is no value to store");
        }
        if (json.length() > MAX_VALUE_BYTES || json.getBytes("UTF-8").length > MAX_VALUE_BYTES) {
            throw new ResponseStatusException(413, "A value may be at most 4 MB");
        }
        try {
            Json.parse(json);
        } catch (IOException | RuntimeException notJson) {
            throw new ResponseStatusException(400, "The value is not JSON");
        }
    }

    private static String name(String value, int max, String what) {
        String name = Text.required(value, max, what);
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) < ' ') {
                throw new ResponseStatusException(400, "That name has control characters");
            }
        }
        return name;
    }

    private static DataValueDto toDto(DataStoreEntry d) {
        return new DataValueDto(d.getEntryKey(), d.getJsonValue(), d.getRevision());
    }
}
