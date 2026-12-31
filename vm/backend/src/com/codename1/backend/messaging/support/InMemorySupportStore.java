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
package com.codename1.backend.messaging.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A [SupportStore] in memory, for tests, demos and development:
/// conversations are lost on restart, and every request works on the same
/// conversation object, so two requests changing one conversation at the
/// same moment can lose a change (an unread count, say). In production use
/// [SqlSupportStore] -- a SQLite file is enough for one instance -- which
/// gives each request its own copy and merges the changes in a transaction.
public final class InMemorySupportStore implements SupportStore {
    private final Map<String, SupportConversation> conversations =
            new HashMap<String, SupportConversation>();
    private final Map<String, SupportFile> files = new HashMap<String, SupportFile>();
    private final List<SupportMessage> messages = new ArrayList<SupportMessage>();
    private long nextId = 1;
    private long fileBytes;
    /// The most file data kept in memory, all conversations together.
    static final long MAX_FILE_BYTES_TOTAL = 256L * 1024 * 1024;

    @Override
    public synchronized void save(SupportConversation conversation) {
        conversations.put(conversation.getId(), conversation);
        conversation.clearDirty();
    }

    @Override
    public synchronized SupportConversation get(String id) {
        return id == null ? null : conversations.get(id);
    }

    @Override
    public synchronized List<SupportConversation> list(SupportConversation.Status status, int limit) {
        List<SupportConversation> out = new ArrayList<SupportConversation>();
        for (SupportConversation c : conversations.values()) {
            if (status == null || c.getStatus() == status) {
                out.add(c);
            }
        }
        java.util.Collections.sort(out, NEWEST_FIRST);
        int n = Math.min(out.size(), Math.max(0, limit));
        List<SupportConversation> page = new ArrayList<SupportConversation>(n);
        for (int i = 0; i < n; i++) {
            page.add(out.get(i));
        }
        return page;
    }

    private static final java.util.Comparator<SupportConversation> NEWEST_FIRST =
            new java.util.Comparator<SupportConversation>() {
                @Override
                public int compare(SupportConversation a, SupportConversation b) {
                    return a.getUpdatedAt() < b.getUpdatedAt() ? 1
                            : a.getUpdatedAt() > b.getUpdatedAt() ? -1 : 0;
                }
            };

    @Override
    public synchronized SupportMessage append(String conversationId, SupportMessage.Author author,
            String authorName, String text, String payload, long timestamp) {
        SupportMessage m = new SupportMessage(nextId++, conversationId, author, authorName, text,
                timestamp);
        m.setPayload(payload);
        eraseIfForgotten(m);
        messages.add(m);
        return m;
    }

    @Override
    public synchronized void update(SupportMessage message) {
        // the stored object is the one the caller changed
        eraseIfForgotten(message);
    }

    private void eraseIfForgotten(SupportMessage m) {
        SupportConversation c = conversations.get(m.getConversationId());
        if (c != null && c.isForgotten()) {
            m.erase();
        }
    }

    @Override
    public synchronized int count(String conversationId) {
        int n = 0;
        for (SupportMessage m : messages) {
            if (m.getConversationId().equals(conversationId)) {
                n++;
            }
        }
        return n;
    }

    @Override
    public synchronized List<SupportMessage> messages(String conversationId, long afterId) {
        List<SupportMessage> out = new ArrayList<SupportMessage>();
        for (int i = firstAfter(afterId); i < messages.size(); i++) {
            SupportMessage m = messages.get(i);
            if (m.getConversationId().equals(conversationId)) {
                out.add(m);
            }
        }
        return out;
    }

    @Override
    public synchronized List<String> searchMessages(String query, int limit) {
        List<String> out = new ArrayList<String>();
        int n = query.length();
        for (int i = messages.size() - 1; i >= 0 && out.size() < limit; i--) {
            SupportMessage m = messages.get(i);
            String t = m.getText();
            if (t == null || out.contains(m.getConversationId())) {
                continue;
            }
            for (int j = 0; j + n <= t.length(); j++) {
                if (t.regionMatches(true, j, query, 0, n)) {
                    out.add(m.getConversationId());
                    break;
                }
            }
        }
        return out;
    }

    @Override
    public synchronized long lastMessageId() {
        return messages.isEmpty() ? 0 : messages.get(messages.size() - 1).getId();
    }

    @Override
    public synchronized List<SupportMessage> messagesAfter(long afterId, int limit) {
        List<SupportMessage> out = new ArrayList<SupportMessage>();
        for (int i = firstAfter(afterId); i < messages.size() && out.size() < limit; i++) {
            out.add(messages.get(i));
        }
        return out;
    }

    @Override
    public synchronized List<SupportConversation> byVisitor(String visitorId, int limit) {
        List<SupportConversation> out = new ArrayList<SupportConversation>();
        for (SupportConversation c : list(null, Integer.MAX_VALUE)) {
            if (c.getVisitorId().equals(visitorId) && out.size() < limit) {
                out.add(c);
            }
        }
        return out;
    }

    @Override
    public synchronized void saveFile(SupportFile file) {
        // Memory is the whole store here, so files have a ceiling of their own.
        if (fileBytes + file.getData().length > MAX_FILE_BYTES_TOTAL) {
            throw new IllegalArgumentException("no room for more files");
        }
        fileBytes += file.getData().length;
        files.put(file.getId(), file);
    }

    @Override
    public synchronized void deleteFile(String id) {
        SupportFile f = files.remove(id);
        if (f != null) {
            fileBytes -= f.getData().length;
        }
    }

    @Override
    public synchronized void deleteFiles(String conversationId) {
        for (SupportFile f : new ArrayList<SupportFile>(files.values())) {
            if (f.getConversationId().equals(conversationId)) {
                deleteFile(f.getId());
            }
        }
    }

    @Override
    public synchronized int fileCount(String conversationId) {
        int n = 0;
        for (SupportFile f : files.values()) {
            if (f.getConversationId().equals(conversationId)) {
                n++;
            }
        }
        return n;
    }

    @Override
    public synchronized void setVisitorSeen(String conversationId, long timestamp) {
        SupportConversation c = conversations.get(conversationId);
        if (c != null) {
            c.setVisitorSeenAt(timestamp);
        }
    }

    @Override
    public synchronized SupportFile file(String id) {
        return id == null ? null : files.get(id);
    }

    private int firstAfter(long afterId) {
        // Ids are dense and start at 1, so the index is the id.
        long idx = afterId < 0 ? 0 : afterId;
        return idx > messages.size() ? messages.size() : (int) idx;
    }

    private final Map<String, String> settings = new HashMap<String, String>();

    @Override
    public synchronized String setting(String key) {
        return key == null ? null : settings.get(key);
    }

    @Override
    public synchronized String updateSetting(String key, SupportStore.SettingUpdate update) {
        String v = update.apply(setting(key));
        setSetting(key, v);
        return v;
    }

    @Override
    public synchronized void setSetting(String key, String value) {
        if (key == null) {
            return;
        }
        if (value == null) {
            settings.remove(key);
        } else {
            settings.put(key, value);
        }
    }
}
