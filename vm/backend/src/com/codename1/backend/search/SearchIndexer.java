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
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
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

    /// The newest write of a document that was sent to an index. The writes that wait
    /// hold it, and with the last of them it goes: nothing older can come then.
    private static final class Published {
        // Of WeakReference, which has no type parameter in the native runtime.
        private static final Map<Published, Object> ALL = new WeakHashMap<Published, Object>();
        private final List<Object> document;
        private long newest;
        private Runnable waiting;
        private boolean busy;

        private Published(List<Object> document) {
            this.document = document;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        static Published of(List<Object> document) {
            synchronized (ALL) {
                Published wanted = new Published(document);
                Object there = ALL.get(wanted);
                Published result = there == null ? null : (Published) ((WeakReference) there).get();
                if (result == null) {
                    result = wanted;
                    // A key that is there already would stay, and go.
                    ALL.remove(wanted);
                    ALL.put(result, new WeakReference(result));
                }
                return result;
            }
        }

        /// Runs `write`, unless one made later was first. While another thread is at
        /// this document, that one does it when it is done: a lock held for as
        /// long as the index takes would stop a carrier of virtual threads.
        void write(long order, Runnable write) {
            synchronized (this) {
                if (order < newest) {
                    return;
                }
                newest = order;
                waiting = write;
                if (busy) {
                    return;
                }
                busy = true;
            }
            Throwable failure = null;
            Runnable next = next();
            while (next != null) {
                try {
                    next.run();
                } catch (Error | RuntimeException err) {
                    // Whoever left the next one here is gone, so that has its turn first.
                    failure = failure == null ? err : failure;
                }
                next = next();
            }
            if (failure instanceof Error) {
                throw (Error) failure;
            }
            if (failure instanceof RuntimeException) {
                throw (RuntimeException) failure;
            }
        }

        private synchronized Runnable next() {
            Runnable result = waiting;
            waiting = null;
            busy = result != null;
            return result;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Published && ((Published) other).document.equals(document);
        }

        @Override
        public int hashCode() {
            return document.hashCode();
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
            // Of all indexers: each session has its own.
            // The server's engine is not asked for here: the first time that opens a
            // database, which the transaction of this thread does not let it.
            final Published published = Published.of(Arrays.<Object>asList(
                    engine != null ? engine : BackendAccess.get().currentConfig(), index, id));
            Runnable write = new Runnable() {
                @Override
                public void run() {
                    // One made later may have been first, in a transaction that the
                    // one of this write was set aside for.
                    published.write(made.order, new Runnable() {
                        @Override
                        public void run() {
                            write(name, id, document);
                        }
                    });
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
    private void write(String index, String id, Map<String, Object> document) {
        try {
            SearchEngine target = engine != null ? engine : SearchEngines.current();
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
