/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.search;

import com.codename1.backend.log.Logger;
import com.codename1.impl.backend.BackendAccess;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.BackendSqlAccess;
import com.codename1.impl.orm.CommitObserver;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.SessionImpl;
import com.codename1.impl.orm.Values;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/// Keeps the index of each `@Searchable` entity in step with what a session
/// committed. The ORM installs one on every session it opens inside a server;
/// an application does not create it.
///
/// The index is written after the data is durable, so a failure here cannot
/// undo the commit: it is logged, and the entity is indexed again the next
/// time it is written.
public final class SearchIndexer implements CommitObserver {
    private static final Logger LOG = Logger.getLogger(SearchIndexer.class);

    private static final AtomicLong ORDER = new AtomicLong();
    // Of all indexers: each session has its own.
    private static final Published PUBLISHED = new Published();

    // Null: the engine of the server whose thread commits.
    private final SearchEngine engine;

    private SearchIndexer(SearchEngine engine) {
        this.engine = engine;
    }

    /// The indexer for a session opened by the calling thread, or null outside
    /// a server, where there is no search engine to write to.
    public static SearchIndexer forServer() {
        return BackendAccess.get().currentConfig() == null ? null : new SearchIndexer(null);
    }

    /// An indexer writing to `engine`, for a session opened outside a server
    /// (`SessionImpl.setCommitObserver`). The caller keeps ownership of it.
    public static SearchIndexer to(SearchEngine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("engine");
        }
        return new SearchIndexer(engine);
    }

    /// The newest write of each document that was sent to an index, of the last
    /// ones: an older one can only come while its transaction is still open.
    private static final class Published {
        private static final int KEPT = 4096;
        private final Map<Object, Long> newest = new LinkedHashMap<Object, Long>();

        synchronized boolean isNewest(Object document, long order) {
            Long last = newest.remove(document);
            boolean result = last == null || last.longValue() < order;
            newest.put(document, result ? Long.valueOf(order) : last);
            if (newest.size() > KEPT) {
                newest.remove(newest.keySet().iterator().next());
            }
            return result;
        }
    }

    /// When a write was made, and whether in a transaction somebody else commits.
    private static final class Note {
        final long order = ORDER.incrementAndGet();
        final boolean joined;

        Note(boolean joined) {
            this.joined = joined;
        }
    }

    @Override
    public Object noted(SessionImpl session, EntityModel<?> model) {
        if (model.searchIndex() == null) {
            return null;
        }
        return new Note(session != null && session.sqlAccess() instanceof BackendSqlAccess
                && ((BackendSqlAccess) session.sqlAccess()).isJoined());
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void committed(EntityModel<?> model, Object entity, int event, Object note) {
        String index = model.searchIndex();
        if (index == null) {
            return;
        }
        try {
            final String id = documentId(model, ((EntityModel) model).identifier(entity));
            // As the entity is now: it may be changed before it is written.
            final Map<String, Object> document = event == REMOVED ? null : document(model, entity);
            final String name = index;
            final Note made = note instanceof Note ? (Note) note : new Note(false);
            Runnable write = new Runnable() {
                @Override
                public void run() {
                    write(name, id, document, made.order);
                }
            };
            // Not inside a transaction of the calling thread: the index is no part
            // of it, and may be on a connection that the transaction holds.
            BackendAccess.get().afterTransaction(write, made.joined, made.order);
        } catch (Exception e) {
            LOG.error("could not update search index {} for {}", index, model.type().getName(), e);
        }
    }

    /// Writes a document, or deletes it for null.
    private void write(String index, String id, Map<String, Object> document, long order) {
        try {
            SearchEngine target = engine != null ? engine : SearchEngines.current();
            if (!PUBLISHED.isNewest(Arrays.asList(target, index, id), order)) {
                // One made later was first here, in a transaction that the one of
                // this write was set aside for.
                return;
            }
            if (document == null) {
                target.delete(index, id);
            } else {
                target.index(index, id, document);
            }
        } catch (Exception e) {
            LOG.error("could not update search index {} for {}", index, id, e);
        }
    }

    /// The search document id of the entity whose identifier is `id` (what
    /// `Session.find` takes): its columns joined by `:`. ASCII letters, digits,
    /// `-` and `_` stand as they are; every other character, `.` and `:`
    /// included, is written `.` and four hex digits. So `42` and a UUID are
    /// unchanged, `a@b.com` is `a.0040b.002ecom`, no two keys share an id, and
    /// every id fits the alphabet Elasticsearch's document paths accept.
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static String documentId(EntityModel model, Object id) {
        Object[] key = model.keyValues(id);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < key.length; i++) {
            if (i > 0) {
                b.append(':');
            }
            String part = String.valueOf(key[i]);
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                        || c == '-' || c == '_') {
                    b.append(c);
                } else {
                    b.append('.');
                    String hex = Integer.toHexString(c);
                    for (int k = hex.length(); k < 4; k++) {
                        b.append('0');
                    }
                    b.append(hex);
                }
            }
        }
        return b.toString();
    }

    /// The search document: each indexed scalar attribute, keyed by column.
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Map document(EntityModel model, Object entity) {
        Map doc = new LinkedHashMap();
        Attribute[] attrs = model.attributes();
        for (int i = 0; i < attrs.length; i++) {
            if (!model.searchField(i)) {
                continue;
            }
            Object v = model.get(entity, i);
            if (model.mapping(i).length() > 0) {
                v = model.parameter(i, v);
            }
            v = Values.storage(v);
            // Binary and structured values have no meaning to a text index, and
            // a null is left out: each write replaces the whole document.
            if (v instanceof String || v instanceof Number || v instanceof Boolean) {
                doc.put(attrs[i].column, v);
            }
        }
        return doc;
    }
}
