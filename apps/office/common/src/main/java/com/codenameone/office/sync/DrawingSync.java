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

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtListener;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.NativeFormat;
import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.SharedList;
import com.codename1.collab.SharedMap;
import com.codename1.collab.SharedObject;
import com.codename1.util.Base64;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A drawing as shared objects: a list of the ids of the canvas's top-level nodes and a
/// map from id to the node's last snapshot, last writer wins per node. A group is one
/// node, so two people editing inside the same group end with one person's group.
///
/// The art model reports that something changed, not what, so each change is found by
/// comparing every top-level node with the snapshot this sync last wrote or applied.
public final class DrawingSync implements PartSync {
    private final ArtModel model;
    private final CollabDocument doc;
    private final String prefix;
    private final Mirror mirror = new Mirror();
    private final Listener listener = new Listener();
    private final Map<String, String> last = new HashMap<String, String>();
    private boolean applying;
    private boolean issuing;
    // the review comments, beside the content
    private final CommentSync comments;

    /// A sync for a drawing.
    ///
    /// #### Parameters
    ///
    /// - `model`: the drawing being edited
    ///
    /// - `doc`: the collaborative document
    ///
    /// - `prefix`: the part's namespace, such as `root/`
    public DrawingSync(ArtModel model, CollabDocument doc, String prefix) {
        this.model = model;
        this.doc = doc;
        this.prefix = prefix;
        model.setIdSuffix("~" + doc.getReplica());
        model.addArtListener(mirror);
        doc.addListener(listener);
        comments = new CommentSync(doc, prefix, CommentSides.drawing(model));
    }

    private SharedList order() {
        return doc.getList(prefix + "nodes");
    }

    private SharedMap nodes() {
        return doc.getMap(prefix + "node");
    }

    private String encode(ArtNode n) {
        ArtDocument d = model.getDocument();
        ArtDocument one = new ArtDocument(d.getWidth(), d.getHeight());
        one.getRoot().add(n.copy());
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NativeFormat.write(one, out);
            return Base64.encodeNoNewline(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode node " + n.getId(), e);
        }
    }

    private static ArtNode decode(String v) {
        if (v == null) {
            return null;
        }
        try {
            ArtDocument d = NativeFormat.read(new ByteArrayInputStream(Base64.decode(v.getBytes(StandardCharsets.UTF_8))));
            List<ArtNode> kids = d.getRoot().getChildren();
            return kids.isEmpty() ? null : kids.get(0);
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public void seed() {
        issuing = true;
        doc.beginGroup();
        try {
            for (ArtNode n : model.getDocument().getRoot().getChildren()) {
                String v = encode(n);
                order().add(n.getId());
                nodes().put(n.getId(), v);
                last.put(n.getId(), v);
            }
        } finally {
            doc.endGroup();
            issuing = false;
        }
        comments.seed();
        doc.clearHistory();
    }

    @Override
    public void load() {
        rebuild();
        comments.load();
    }

    @Override
    public void detach() {
        comments.detach();
        model.removeArtListener(mirror);
        doc.removeListener(listener);
    }

    /// Brings the canvas in line with the shared objects, replacing only the nodes whose
    /// snapshot differs from what is on the canvas.
    private void rebuild() {
        applying = true;
        try {
            List<String> want = order().toList();
            List<ArtNode> kids = new ArrayList<ArtNode>(model.getDocument().getRoot().getChildren());
            for (ArtNode n : kids) {
                String v = nodes().get(n.getId());
                if (!want.contains(n.getId()) || v == null || !v.equals(last.get(n.getId()))) {
                    model.remove(n);
                    last.remove(n.getId());
                }
            }
            for (int i = 0; i < want.size(); i++) {
                String id = want.get(i);
                if (model.findById(id) != null) {
                    continue;
                }
                String v = nodes().get(id);
                ArtNode n = decode(v);
                if (n != null) {
                    n.setId(id);
                    model.insert(null, Math.min(i, model.getDocument().getRoot().getChildren().size()), n);
                    last.put(id, v);
                }
            }
            // a collaborator's reorder (bring to front, send back) moves nodes it did not change
            for (int i = 0; i < want.size(); i++) {
                List<ArtNode> now = model.getDocument().getRoot().getChildren();
                if (i < now.size() && !now.get(i).getId().equals(want.get(i))) {
                    ArtNode n = model.findById(want.get(i));
                    if (n != null) {
                        model.remove(n);
                        model.insert(null, Math.min(i, model.getDocument().getRoot().getChildren().size()), n);
                    }
                }
            }
        } finally {
            applying = false;
        }
    }

    /// Model edits into operations.
    private final class Mirror implements ArtListener {
        @Override
        public void artChanged(ArtModel m, boolean contentChanged) {
            if (applying || !contentChanged) {
                return;
            }
            issuing = true;
            doc.beginGroup();
            try {
                List<ArtNode> kids = m.getDocument().getRoot().getChildren();
                List<String> now = new ArrayList<String>();
                for (ArtNode n : kids) {
                    now.add(n.getId());
                }
                SharedList order = order();
                for (int i = order.size() - 1; i >= 0; i--) {
                    if (!now.contains(order.get(i))) {
                        last.remove(order.get(i));
                        order.remove(i, 1);
                    }
                }
                List<String> ids = order.toList();
                for (int i = 0; i < kids.size(); i++) {
                    ArtNode n = kids.get(i);
                    int at = ids.indexOf(n.getId());
                    if (at < 0) {
                        order.insert(Math.min(i, order.size()), n.getId());
                    } else if (at != i) {
                        order.move(at, i);
                    }
                    String v = encode(n);
                    if (!v.equals(last.get(n.getId()))) {
                        nodes().put(n.getId(), v);
                        last.put(n.getId(), v);
                    }
                    ids = order.toList();
                }
            } finally {
                doc.endGroup();
                issuing = false;
            }
        }
    }

    /// Operations this replica did not issue from the model, into the model.
    private final class Listener extends CollabAdapter {
        private void touched(SharedObject o) {
            if (!issuing && o.getName().startsWith(prefix)) {
                rebuild();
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
