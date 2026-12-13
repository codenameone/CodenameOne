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
package com.codenameone.office.sync;

import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.SharedList;
import com.codename1.collab.SharedMap;
import com.codename1.collab.SharedObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A part's review comments as shared objects, for every editor alike: a list of comment ids
/// in order and a map from id to the comment's fields, last writer wins per comment. A reply
/// is a comment of its own, so two people replying to one thread at once both keep their
/// reply, and a resolve meets a concurrent reply without losing either.
///
/// The editor's side of it is a [Side]: what the comments are now, as encoded strings keyed
/// by id, and how to replace them with what the collaborators agreed on.
public final class CommentSync {
    /// An editor's comments as this sync sees them.
    public interface Side {
        /// The comments now, in order.
        ///
        /// #### Returns
        ///
        /// each comment as `{id, encoded}`, the encoding made with [CommentSync#encode(String[])]
        List<String[]> read();

        /// Replaces the comments with these, in order.
        ///
        /// #### Parameters
        ///
        /// - `encoded`: each comment as [#read()] encodes it
        void write(List<String> encoded);

        /// Calls back after every local change of the comments, and stops when told.
        ///
        /// #### Parameters
        ///
        /// - `r`: called after a change
        ///
        /// #### Returns
        ///
        /// what stops it
        Runnable listen(Runnable r);
    }

    private final CollabDocument doc;
    private final String prefix;
    private final Side side;
    private final Map<String, String> last = new HashMap<String, String>();
    private final Listener listener = new Listener();
    private final Runnable stop;
    private boolean applying;
    private boolean issuing;

    /// Mirrors a part's comments.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the collaborative document
    /// - `prefix`: the part's namespace
    /// - `side`: the editor's comments
    public CommentSync(CollabDocument doc, String prefix, Side side) {
        this.doc = doc;
        this.prefix = prefix;
        this.side = side;
        doc.addListener(listener);
        stop = side.listen(this::push);
    }

    private SharedList order() {
        return doc.getList(prefix + "cmtIds");
    }

    private SharedMap values() {
        return doc.getMap(prefix + "cmt");
    }

    /// Writes the comments as they are, inside the part's seed.
    public void seed() {
        push();
    }

    /// Takes the comments from the shared objects, after the file is opened.
    public void load() {
        pull();
    }

    /// Stops mirroring.
    public void detach() {
        doc.removeListener(listener);
        stop.run();
    }

    // this replica changed its comments: write what differs from what was last agreed
    private void push() {
        if (applying) {
            return;
        }
        List<String[]> now = side.read();
        Map<String, String> ids = new HashMap<String, String>();
        for (String[] c : now) {
            ids.put(c[0], c[1]);
        }
        issuing = true;
        doc.beginGroup();
        try {
            SharedList order = order();
            for (int i = order.size() - 1; i >= 0; i--) {
                String id = order.get(i);
                if (!ids.containsKey(id) && last.containsKey(id)) {
                    order.remove(i, 1);
                    values().remove(id);
                    last.remove(id);
                }
            }
            List<String> known = order.toList();
            for (String[] c : now) {
                if (!known.contains(c[0])) {
                    order.add(c[0]);
                }
                if (!c[1].equals(last.get(c[0]))) {
                    values().put(c[0], c[1]);
                    last.put(c[0], c[1]);
                }
            }
        } finally {
            doc.endGroup();
            issuing = false;
        }
    }

    // the shared objects changed: the comments become what they say, when that differs
    private void pull() {
        List<String> want = new ArrayList<String>();
        Map<String, String> seen = new HashMap<String, String>();
        SharedMap values = values();
        for (String id : order().toList()) {
            String v = values.get(id);
            if (v != null && !seen.containsKey(id)) {
                want.add(v);
                seen.put(id, v);
            }
        }
        List<String> have = new ArrayList<String>();
        for (String[] c : side.read()) {
            have.add(c[1]);
        }
        last.clear();
        last.putAll(seen);
        if (want.equals(have)) {
            return;
        }
        applying = true;
        try {
            side.write(want);
        } finally {
            applying = false;
        }
    }

    /// Joins fields into one string that [#decode(String)] splits back exactly; a null field
    /// stays null.
    ///
    /// #### Parameters
    ///
    /// - `fields`: the fields
    ///
    /// #### Returns
    ///
    /// the encoding
    public static String encode(String... fields) {
        StringBuilder b = new StringBuilder();
        for (String f : fields) {
            if (f == null) {
                b.append('~');
            } else {
                b.append(f.length()).append(':').append(f);
            }
        }
        return b.toString();
    }

    /// The fields [#encode(String...)] joined.
    ///
    /// #### Parameters
    ///
    /// - `s`: the encoding
    ///
    /// #### Returns
    ///
    /// the fields, nulls kept
    public static List<String> decode(String s) {
        List<String> out = new ArrayList<String>();
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) == '~') {
                out.add(null);
                i++;
                continue;
            }
            int colon = s.indexOf(':', i);
            if (colon < 0) {
                break;
            }
            int len;
            try {
                len = Integer.parseInt(s.substring(i, colon));
            } catch (NumberFormatException e) {
                break;
            }
            int end = Math.min(s.length(), colon + 1 + len);
            out.add(s.substring(colon + 1, end));
            i = end;
        }
        return out;
    }

    private final class Listener extends CollabAdapter {
        private void touched(SharedObject o) {
            String n = o.getName();
            if (!issuing && (n.equals(prefix + "cmtIds") || n.equals(prefix + "cmt"))) {
                pull();
            }
        }

        @Override
        public void inserted(SharedObject object, int index, String value, boolean remote) {
            touched(object);
        }

        @Override
        public void deleted(SharedObject object, int index, String value, boolean remote) {
            touched(object);
        }

        @Override
        public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
            touched(map);
        }
    }
}
