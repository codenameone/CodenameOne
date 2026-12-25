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
import com.codename1.collab.SharedText;
import com.codename1.util.Base64;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentListener;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A word-processing document as shared objects: a list of block ids in document order,
/// a `SharedText` per paragraph, and a map from block id to the block's last snapshot.
///
/// Text merges character by character, so two people typing into one paragraph both
/// keep what they typed. Everything else about a block (its style, alignment, list
/// level, a table, a picture) is last writer wins, at block granularity: a snapshot is
/// written when a block is created or when it changes without its text changing. When
/// a snapshot arrives, its formatting is taken and its text is brought back in line
/// with the paragraph's shared text, so a style change never undoes concurrent typing.
public final class DocSync implements PartSync {
    private final DocumentModel model;
    private final CollabDocument doc;
    private final String prefix;
    private final Mirror mirror = new Mirror();
    private final Listener listener = new Listener();
    private boolean applying;
    private boolean issuing;
    // the review comments, beside the content
    private final CommentSync comments;
    // this person's caret and selection, moved along by what others insert and delete
    private Caret caret;
    // text a collaborator's Enter took out of the caret's paragraph, with the caret inside
    // it, until it arrives at the start of the paragraph after: the caret goes with it
    private String movedFrom;
    private String movedText;
    private int movedWithin;

    /// This person's caret and selection, which an edit someone else makes before them has to
    /// move: left where they were, the next key typed lands inside the collaborator's text.
    public interface Caret {
        /// The selection's anchor, the caret when nothing is selected, or null.
        ///
        /// #### Returns
        ///
        /// the anchor
        TextPosition anchor();

        /// The caret, or null when there is none.
        ///
        /// #### Returns
        ///
        /// the caret
        TextPosition caret();

        /// Moves the selection, without scrolling to it.
        ///
        /// #### Parameters
        ///
        /// - `anchor`: the new anchor
        ///
        /// - `caret`: the new caret
        void select(TextPosition anchor, TextPosition caret);
    }

    /// A sync for a document.
    ///
    /// #### Parameters
    ///
    /// - `model`: the document being edited
    ///
    /// - `doc`: the collaborative document
    ///
    /// - `prefix`: the part's namespace, such as `root/`
    public DocSync(DocumentModel model, CollabDocument doc, String prefix) {
        this.model = model;
        this.doc = doc;
        this.prefix = prefix;
        model.setIdSuffix("~" + doc.getReplica());
        model.addDocumentListener(mirror);
        doc.addListener(listener);
        comments = new CommentSync(doc, prefix, CommentSides.docs(model));
    }

    /// Tells the sync where this person's caret is, so remote edits move it.
    ///
    /// #### Parameters
    ///
    /// - `value`: the caret, or null
    public void setCaret(Caret value) {
        caret = value;
    }

    // where a position goes when `length` characters are inserted (positive) or deleted
    // (negative) at `index` of `id`; a position at the very place of an insert stays before it
    private static TextPosition shifted(TextPosition at, String id, int index, int length) {
        if (at == null || !at.paragraphId.equals(id) || at.offset <= index) {
            return at;
        }
        if (length >= 0) {
            return new TextPosition(id, at.offset + length);
        }
        return new TextPosition(id, Math.max(index, at.offset + length));
    }

    // `a` and `c` are the selection from before the edit: the view has already clamped its
    // own into the changed paragraph, which loses where it was
    private void moveCaret(TextPosition a, TextPosition c, String id, int index, int length, String tail) {
        if (caret == null || c == null) {
            return;
        }
        if (tail != null && c.paragraphId.equals(id) && c.offset > index) {
            // the tail of the caret's paragraph, the caret in it: an Enter elsewhere, its text on
            // its way to a new paragraph
            movedFrom = id;
            movedText = tail;
            movedWithin = c.offset - index;
        }
        TextPosition na = shifted(a, id, index, length);
        TextPosition nc = shifted(c, id, index, length);
        if (!samePosition(na, caret.anchor()) || !samePosition(nc, caret.caret())) {
            caret.select(na, nc);
        }
    }

    private static boolean samePosition(TextPosition x, TextPosition y) {
        return x == null ? y == null : x.equals(y);
    }

    private int paragraphLength(String id) {
        Paragraph p = model.findParagraph(id);
        return p == null ? 0 : p.plainText().length();
    }

    // the text an Enter took out of the caret's paragraph reached the paragraph after it
    private void followMovedText(String id) {
        if (movedText == null || caret == null || id.equals(movedFrom)) {
            return;
        }
        int at = indexOfBlock(id);
        Paragraph p = model.findParagraph(id);
        if (at <= 0 || p == null || !model.getDocument().blocks.get(at - 1).id().equals(movedFrom)
                || !p.plainText().startsWith(movedText)) {
            return;
        }
        TextPosition c = caret.caret();
        if (c != null && c.paragraphId.equals(movedFrom)) {
            TextPosition to = new TextPosition(id, movedWithin);
            caret.select(to, to);
        }
        movedText = null;
        movedFrom = null;
    }

    private SharedList order() {
        return doc.getList(prefix + "blocks");
    }

    private SharedMap snapshots() {
        return doc.getMap(prefix + "block");
    }

    private SharedText text(String blockId) {
        return doc.getText(prefix + "t/" + blockId);
    }

    @Override
    public void seed() {
        issuing = true;
        doc.beginGroup();
        try {
            List<Block> blocks = model.getDocument().blocks;
            for (Block b : blocks) {
                order().add(b.id());
                writeBlock(b, true);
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
        applying = true;
        try {
            List<Block> blocks = new ArrayList<Block>();
            for (String id : order().toList()) {
                Block b = sharedBlock(id);
                if (b != null) {
                    blocks.add(b);
                }
            }
            Document d = model.getDocument();
            if (blocks.isEmpty()) {
                blocks.add(new Paragraph(model.newId('p'), RichText.EMPTY));
            }
            model.reset(d.withBlocks(blocks));
        } finally {
            applying = false;
        }
        comments.load();
    }

    @Override
    public void detach() {
        comments.detach();
        model.removeDocumentListener(mirror);
        doc.removeListener(listener);
    }

    /// The block a snapshot holds, with a paragraph's text taken from its shared text.
    private Block sharedBlock(String id) {
        Block b = decode(snapshots().get(id));
        if (b instanceof Paragraph) {
            String shared = text(id).toString();
            Paragraph p = (Paragraph) b;
            if (!shared.equals(p.plainText())) {
                p = withPlainText(p, shared);
            }
            return p;
        }
        return b;
    }

    /// `p` with its text changed to `target` by one splice, keeping the styles around it.
    private Paragraph withPlainText(Paragraph p, String target) {
        DocumentModel scratch = new DocumentModel(single(p));
        String now = p.plainText();
        int start = commonPrefix(now, target);
        int end = commonSuffix(now, target, start);
        scratch.delete(new TextPosition(p.id, start), new TextPosition(p.id, now.length() - end));
        String ins = target.substring(start, target.length() - end);
        if (ins.length() > 0) {
            Paragraph cur = scratch.findParagraph(p.id);
            scratch.insertText(new TextPosition(p.id, start), ins, DocumentModel.typingStyle(cur, start));
        }
        return scratch.findParagraph(p.id);
    }

    private static Document single(Block b) {
        List<Block> one = new ArrayList<Block>();
        one.add(b);
        return new Document(one, PageSpec.A4, "", 1);
    }

    static int commonPrefix(String a, String b) {
        int n = Math.min(a.length(), b.length());
        int i = 0;
        while (i < n && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        return i;
    }

    static int commonSuffix(String a, String b, int prefix) {
        int n = Math.min(a.length(), b.length()) - prefix;
        int i = 0;
        while (i < n && a.charAt(a.length() - 1 - i) == b.charAt(b.length() - 1 - i)) {
            i++;
        }
        return i;
    }

    private void writeBlock(Block b, boolean withText) {
        snapshots().put(b.id(), encode(b));
        if (withText && b instanceof Paragraph) {
            SharedText t = text(b.id());
            String s = ((Paragraph) b).plainText();
            if (t.length() > 0) {
                t.replace(0, t.length(), s);
            } else if (s.length() > 0) {
                t.insert(0, s);
            }
        }
    }

    static String encode(Block b) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            single(b).write(out, Document.Format.NATIVE);
            return Base64.encodeNoNewline(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode block " + b.id(), e);
        }
    }

    static Block decode(String s) {
        if (s == null) {
            return null;
        }
        try {
            Document d = Document.read(new ByteArrayInputStream(Base64.decode(s.getBytes("UTF-8"))),
                    Document.Format.NATIVE);
            return d.blocks.isEmpty() ? null : d.blocks.get(0);
        } catch (IOException e) {
            return null;
        }
    }

    /// Inserts a block after the nearest block before it in the shared order that the
    /// model already has.
    private void insertInOrder(String id, Block b) {
        List<String> ids = order().toList();
        int pos = ids.indexOf(id);
        if (pos < 0) {
            return;
        }
        int at = 0;
        for (int i = pos - 1; i >= 0; i--) {
            int m = indexOfBlock(ids.get(i));
            if (m >= 0) {
                at = m + 1;
                break;
            }
        }
        model.insertBlock(at, b);
    }

    private int indexOfBlock(String id) {
        List<Block> blocks = model.getDocument().blocks;
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /// Model edits into operations.
    private final class Mirror implements DocumentListener {
        @Override
        public void documentChanged(DocumentModel m, Document before, Document after) {
            if (applying) {
                return;
            }
            movedText = null;
            movedFrom = null;
            issuing = true;
            doc.beginGroup();
            try {
                Map<String, Block> old = new HashMap<String, Block>();
                for (Block b : before.blocks) {
                    old.put(b.id(), b);
                }
                Set<String> now = new HashSet<String>();
                for (Block b : after.blocks) {
                    now.add(b.id());
                }
                SharedList order = order();
                for (int i = order.size() - 1; i >= 0; i--) {
                    if (!now.contains(order.get(i))) {
                        order.remove(i, 1);
                    }
                }
                List<String> ids = order.toList();
                for (int i = 0; i < after.blocks.size(); i++) {
                    Block b = after.blocks.get(i);
                    Block was = old.get(b.id());
                    if (i >= ids.size() || !ids.get(i).equals(b.id())) {
                        int at = ids.indexOf(b.id());
                        if (at >= 0) {
                            order.move(at, i);
                        } else {
                            order.insert(i, b.id());
                            writeBlock(b, true);
                        }
                        ids = order.toList();
                    } else if (was != null && was != b) { //NOPMD CompareObjectsWithEquals - blocks are immutable, a new object is a change
                        changed(was, b);
                    }
                }
            } finally {
                doc.endGroup();
                issuing = false;
            }
        }

        /// True when `b` is `was` with characters typed or deleted in one place and
        /// nothing else: same paragraph attributes, the same styles on the untouched
        /// text, and the typed characters in the style of the text next to them.
        private boolean onlyTyped(Paragraph was, Paragraph b, int start, int end) {
            if (!was.withText(b.text).equals(b)) {
                return false;
            }
            RichText x = was.text;
            RichText y = b.text;
            int xl = x.length();
            int yl = y.length();
            for (int i = 0; i < start; i++) {
                if (!same(x.styleAt(i), y.styleAt(i))) {
                    return false;
                }
            }
            for (int i = 0; i < end; i++) {
                if (!same(x.styleAt(xl - 1 - i), y.styleAt(yl - 1 - i))) {
                    return false;
                }
            }
            if (yl - end > start) {
                TextStyle typed = y.styleAt(start);
                for (int i = start + 1; i < yl - end; i++) {
                    if (!same(typed, y.styleAt(i))) {
                        return false;
                    }
                }
                boolean likeBefore = start > 0 && same(typed, x.styleAt(start - 1));
                boolean likeAfter = end > 0 && same(typed, x.styleAt(xl - end));
                return likeBefore || likeAfter || xl == 0;
            }
            return true;
        }

        private boolean same(TextStyle a, TextStyle z) {
            return a == null ? z == null : a.equals(z);
        }

        private void changed(Block was, Block b) {
            if (b instanceof Paragraph && was instanceof Paragraph) {
                String a = ((Paragraph) was).plainText();
                String z = ((Paragraph) b).plainText();
                if (!a.equals(z)) {
                    int start = commonPrefix(a, z);
                    int end = commonSuffix(a, z, start);
                    text(b.id()).replace(start, a.length() - end - start,
                            z.substring(start, z.length() - end));
                    // a source pane re-parse changes text and formatting in one step
                    // (typing **bold** makes new text AND a bold run). Only plain typing
                    // may skip the snapshot, or peers get the words and lose the bold.
                    if (!onlyTyped((Paragraph) was, (Paragraph) b, start, end)) {
                        writeBlock(b, false);
                    }
                    return;
                }
            }
            writeBlock(b, !(b instanceof Paragraph));
        }
    }

    /// Operations this replica did not issue from the model, into the model.
    private final class Listener extends CollabAdapter {
        private boolean mine(SharedObject o) {
            return !issuing && o.getName().startsWith(prefix);
        }

        @Override
        public void inserted(SharedObject object, int index, String value, boolean remote) {
            if (!mine(object)) {
                return;
            }
            applying = true;
            try {
                String name = object.getName();
                if (name.equals(prefix + "blocks")) {
                    Block b = sharedBlock(value);
                    if (b != null && indexOfBlock(value) < 0) {
                        insertInOrder(value, b);
                        followMovedText(value);
                    }
                } else if (name.startsWith(prefix + "t/")) {
                    String id = name.substring(prefix.length() + 2);
                    Paragraph p = model.findParagraph(id);
                    if (p != null) {
                        TextPosition a = caret == null ? null : caret.anchor();
                        TextPosition c = caret == null ? null : caret.caret();
                        model.insertText(new TextPosition(id, index), value, DocumentModel.typingStyle(p, index));
                        moveCaret(a, c, id, index, value.length(), null);
                        if (index == 0) {
                            followMovedText(id);
                        }
                    }
                }
            } finally {
                applying = false;
            }
        }

        @Override
        public void deleted(SharedObject object, int index, String value, boolean remote) {
            if (!mine(object)) {
                return;
            }
            applying = true;
            try {
                String name = object.getName();
                if (name.equals(prefix + "blocks")) {
                    int at = indexOfBlock(value);
                    if (at >= 0 && model.size() > 1) {
                        model.removeBlock(at);
                    }
                } else if (name.startsWith(prefix + "t/")) {
                    String id = name.substring(prefix.length() + 2);
                    if (model.findParagraph(id) != null) {
                        TextPosition a = caret == null ? null : caret.anchor();
                        TextPosition c = caret == null ? null : caret.caret();
                        // whether the deletion takes the paragraph's tail is a question about
                        // the text before it, so it is asked first
                        boolean tail = index + value.length() >= paragraphLength(id);
                        model.delete(new TextPosition(id, index), new TextPosition(id, index + value.length()));
                        moveCaret(a, c, id, index, -value.length(), tail ? value : null);
                    }
                }
            } finally {
                applying = false;
            }
        }

        @Override
        public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
            if (!mine(map) || !map.getName().equals(prefix + "block")) {
                return;
            }
            applying = true;
            try {
                int at = indexOfBlock(key);
                Block b = sharedBlock(key);
                if (b == null) {
                    return;
                }
                if (at >= 0) {
                    model.setBlock(at, b);
                } else {
                    // the block's place in the order arrived before its snapshot
                    insertInOrder(key, b);
                    followMovedText(key);
                }
            } finally {
                applying = false;
            }
        }
    }
}
