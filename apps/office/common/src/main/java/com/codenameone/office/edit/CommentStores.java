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
package com.codenameone.office.edit;

import com.codename1.art.ArtComment;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideComment;
import com.codename1.presentation.SlideView;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.ThreadedComment;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.ui.CommentStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Each editor's comment model as the shared [CommentStore]: Docs' threaded comments, Sheets'
/// threaded cell comments, Slides' slide and element comments and Draw's drawing comments, so
/// the one [com.codenameone.office.ui.CommentsPane] and the one set of comment commands serve
/// them all.
public final class CommentStores {
    private CommentStores() {
    }

    /// The store for an editor.
    ///
    /// #### Parameters
    ///
    /// - `editor`: the editor
    ///
    /// #### Returns
    ///
    /// its comments
    public static CommentStore of(PartEditor editor) {
        DocumentView doc = EditorTools.documentView(editor);
        if (doc != null) {
            return new Docs(editor, doc);
        }
        DataGrid grid = EditorTools.grid(editor);
        if (grid != null) {
            return new Sheets(editor, grid);
        }
        SlideView slides = EditorTools.slideView(editor);
        if (slides != null) {
            return new Slides(editor, slides);
        }
        if (editor instanceof PartEditors.DrawingEditor) {
            return new Drawing(editor, ((PartEditors.DrawingEditor) editor).getModel());
        }
        throw new IllegalArgumentException("No comments for " + editor.getKind());
    }

    /// Who new comments are signed with: the signed-in user, else "You".
    ///
    /// #### Returns
    ///
    /// the name
    public static String author() {
        String u = OfficeServer.user();
        return u == null || u.length() == 0 ? "You" : u;
    }

    static String now() {
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        StringBuilder b = new StringBuilder();
        b.append(c.get(java.util.Calendar.YEAR)).append('-');
        pad(b, c.get(java.util.Calendar.MONTH) + 1).append('-');
        pad(b, c.get(java.util.Calendar.DAY_OF_MONTH)).append('T');
        pad(b, c.get(java.util.Calendar.HOUR_OF_DAY)).append(':');
        pad(b, c.get(java.util.Calendar.MINUTE)).append(':');
        pad(b, c.get(java.util.Calendar.SECOND)).append('Z');
        return b.toString();
    }

    private static StringBuilder pad(StringBuilder b, int v) {
        if (v < 10) {
            b.append('0');
        }
        return b.append(v);
    }

    // Excel wants a thread comment's id to be a GUID in braces, or it offers to repair the file
    private static final java.util.Random RANDOM = new java.util.Random();

    static String guid() {
        String hex = "0123456789ABCDEF";
        StringBuilder b = new StringBuilder("{");
        for (int i = 0; i < 32; i++) {
            if (i == 8 || i == 12 || i == 16 || i == 20) {
                b.append('-');
            }
            b.append(hex.charAt(RANDOM.nextInt(16)));
        }
        return b.append('}').toString();
    }

    static String newId(String prefix) {
        return prefix + Long.toString(System.currentTimeMillis(), 36) + Integer.toString(RANDOM.nextInt(1296), 36);
    }

    /// A spreadsheet cell's name, "B4".
    ///
    /// #### Parameters
    ///
    /// - `row`: zero based
    /// - `col`: zero based
    ///
    /// #### Returns
    ///
    /// the name
    public static String cellName(int row, int col) {
        StringBuilder b = new StringBuilder();
        int c = col + 1;
        while (c > 0) {
            int m = (c - 1) % 26;
            b.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return b.append(row + 1).toString();
    }

    // listeners, told after a change made here and after every edit of the file
    abstract static class Base implements CommentStore {
        private final List<Runnable> listeners = new ArrayList<Runnable>();

        Base(PartEditor editor) {
            editor.addEditListener(this::fire);
        }

        final void fire() {
            for (Runnable r : new ArrayList<Runnable>(listeners)) {
                r.run();
            }
        }

        @Override
        public void addChangeListener(Runnable r) {
            listeners.add(r);
        }
    }

    // ---- Docs: Word's threaded comments ----
    static final class Docs extends Base {
        private static final int QUOTE_LENGTH = 48;
        private final DocumentView view;

        Docs(PartEditor editor, DocumentView view) {
            super(editor);
            this.view = view;
            view.addCaretListener(e -> fire());
        }

        private Document doc() {
            return view.getModel().getDocument();
        }

        private Comment root(Comment c) {
            while (c != null && c.parentId != null && doc().comment(c.parentId) != null) {
                c = doc().comment(c.parentId);
            }
            return c;
        }

        @Override
        public List<Thread> threads() {
            Map<String, List<Entry>> by = new LinkedHashMap<String, List<Entry>>();
            Map<String, Comment> roots = new LinkedHashMap<String, Comment>();
            for (Comment c : doc().comments) {
                Comment r = root(c);
                if (!by.containsKey(r.id)) {
                    by.put(r.id, new ArrayList<Entry>());
                    roots.put(r.id, r);
                }
            }
            for (Comment c : doc().comments) {
                by.get(root(c).id).add(new Entry(c.id, c.author, c.date, c.text));
            }
            List<Thread> out = new ArrayList<Thread>();
            int n = 1;
            for (Map.Entry<String, Comment> e : roots.entrySet()) {
                List<Entry> list = by.get(e.getKey());
                // the root first, whatever order the file kept them in
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).id.equals(e.getKey()) && i > 0) {
                        list.add(0, list.remove(i));
                    }
                }
                out.add(new Thread(e.getKey(), quote(e.getValue(), n++), e.getValue().resolved, list));
            }
            return out;
        }

        // the text the comment is on, quoted as a reviewer reads it; a comment on no text
        // (a point, or text since deleted) keeps its number
        private String quote(Comment c, int n) {
            String t = c.startId == null || c.endId == null ? ""
                    : view.getModel().textBetween(new TextPosition(c.startId, c.start), new TextPosition(c.endId, c.end));
            StringBuilder b = new StringBuilder();
            boolean space = false;
            for (int i = 0; i < t.length() && b.length() < QUOTE_LENGTH; i++) {
                char ch = t.charAt(i);
                if (ch <= ' ') {
                    space = b.length() > 0;
                    continue;
                }
                if (space) {
                    b.append(' ');
                    space = false;
                }
                b.append(ch);
            }
            if (b.length() == 0) {
                return "Text, comment " + n;
            }
            boolean cut = b.length() >= QUOTE_LENGTH;
            return "\"" + b.toString() + (cut ? "...\"" : "\"");
        }

        @Override
        public String target() {
            TextPosition[] sel = view.getSelection();
            return sel == null ? null : "the selected text";
        }

        @Override
        public String current() {
            List<Comment> here = view.getCommentsAtCaret();
            return here.isEmpty() ? null : root(here.get(here.size() - 1)).id;
        }

        // a document's comments are signed with its model's author, which only the Docs
        // "Change author name" option sets; unset, it is the name every other editor signs with
        private void signed() {
            String a = view.getModel().getAuthor();
            if (a == null || a.length() == 0) {
                view.getModel().setAuthor(author());
            }
        }

        @Override
        public String add(String text) {
            signed();
            Comment c = view.commentSelection(text);
            fire();
            return c == null ? null : c.id;
        }

        @Override
        public boolean reply(String threadId, String text) {
            signed();
            boolean ok = threadId != null && view.getModel().replyToComment(threadId, text) != null;
            fire();
            return ok;
        }

        @Override
        public boolean setResolved(String threadId, boolean resolved) {
            boolean ok = threadId != null && view.getModel().setCommentResolved(threadId, resolved);
            fire();
            return ok;
        }

        @Override
        public boolean delete(String threadId) {
            boolean ok = threadId != null && view.getModel().removeComment(threadId);
            fire();
            return ok;
        }

        @Override
        public int[] marker(String threadId) {
            Comment c = doc().comment(threadId);
            if (c == null || c.startId == null) {
                return null;
            }
            int[] r = view.rectForPosition(new TextPosition(c.startId, c.start));
            if (r == null || r.length < 4 || r[2] < 0) {
                return null;
            }
            // beside the text, in the right margin of the page, as Pages draws it
            return new int[] {view.getAbsoluteX() + view.getWidth() - 1, r[1]};
        }

        @Override
        public void reveal(String threadId) {
            Comment c = doc().comment(threadId);
            if (c != null) {
                view.setSelection(new TextPosition(c.startId, c.start), new TextPosition(c.endId, c.end));
            }
        }
    }

    // ---- Sheets: Excel's threaded cell comments ----
    static final class Sheets extends Base {
        private final DataGrid grid;

        Sheets(PartEditor editor, DataGrid grid) {
            super(editor);
            this.grid = grid;
        }

        private Sheet sheet() {
            return SheetData.sheetOf(grid);
        }

        @Override
        public List<Thread> threads() {
            List<Thread> out = new ArrayList<Thread>();
            Sheet s = sheet();
            if (s == null) {
                return out;
            }
            for (int[] at : s.getCommentedCells()) {
                List<ThreadedComment> t = s.getThreadedComments(at[0], at[1]);
                if (t.isEmpty()) {
                    continue;
                }
                List<Entry> es = new ArrayList<Entry>();
                for (ThreadedComment c : t) {
                    es.add(new Entry(c.id, c.author, c.date, c.text));
                }
                out.add(new Thread(key(at[0], at[1]), cellName(at[0], at[1]), t.get(0).resolved, es));
            }
            return out;
        }

        private static String key(int row, int col) {
            return row + ":" + col;
        }

        private static int[] cell(String key) {
            int c = key == null ? -1 : key.indexOf(':');
            if (c < 0) {
                return new int[0];
            }
            try {
                return new int[] {Integer.parseInt(key.substring(0, c)), Integer.parseInt(key.substring(c + 1))};
            } catch (NumberFormatException ex) {
                return new int[0];
            }
        }

        @Override
        public String target() {
            int r = grid.getSelectedRow();
            int c = grid.getSelectedColumn();
            return r < 0 || c < 0 || sheet() == null ? null : cellName(r, c);
        }

        @Override
        public String current() {
            int r = grid.getSelectedRow();
            int c = grid.getSelectedColumn();
            if (r < 0 || c < 0 || sheet() == null || sheet().getThreadedComments(r, c).isEmpty()) {
                return null;
            }
            return key(r, c);
        }

        @Override
        public String add(String text) {
            int r = grid.getSelectedRow();
            int c = grid.getSelectedColumn();
            if (r < 0 || c < 0 || sheet() == null) {
                return null;
            }
            List<ThreadedComment> t = new ArrayList<ThreadedComment>(sheet().getThreadedComments(r, c));
            boolean resolved = !t.isEmpty() && t.get(0).resolved;
            t.add(new ThreadedComment(guid(), t.isEmpty() ? null : t.get(0).id, author(), now(), text, resolved));
            sheet().setThreadedComments(r, c, t);
            fire();
            return key(r, c);
        }

        @Override
        public boolean reply(String threadId, String text) {
            int[] at = cell(threadId);
            if (at.length < 2 || sheet() == null) {
                return false;
            }
            List<ThreadedComment> t = new ArrayList<ThreadedComment>(sheet().getThreadedComments(at[0], at[1]));
            if (t.isEmpty()) {
                return false;
            }
            t.add(new ThreadedComment(guid(), t.get(0).id, author(), now(), text, false));
            sheet().setThreadedComments(at[0], at[1], t);
            fire();
            return true;
        }

        @Override
        public boolean setResolved(String threadId, boolean resolved) {
            int[] at = cell(threadId);
            if (at.length < 2 || sheet() == null) {
                return false;
            }
            List<ThreadedComment> t = new ArrayList<ThreadedComment>(sheet().getThreadedComments(at[0], at[1]));
            if (t.isEmpty()) {
                return false;
            }
            ThreadedComment r = t.get(0);
            t.set(0, new ThreadedComment(r.id, null, r.author, r.date, r.text, resolved));
            sheet().setThreadedComments(at[0], at[1], t);
            fire();
            return true;
        }

        @Override
        public boolean delete(String threadId) {
            int[] at = cell(threadId);
            if (at.length < 2 || sheet() == null) {
                return false;
            }
            sheet().setThreadedComments(at[0], at[1], null);
            fire();
            return true;
        }

        @Override
        public int[] marker(String threadId) {
            int[] at = cell(threadId);
            if (at.length < 2 || CommentStore.find(this, threadId) == null) {
                return null;
            }
            int r = SheetData.viewRow(grid, at[0]);
            if (r < 0) {
                return null;
            }
            int[] out = new int[4];
            grid.getCellBounds(r, at[1], out);
            if (out[2] <= 0 || out[3] <= 0) {
                return null;
            }
            return new int[] {grid.getAbsoluteX() + out[0] + out[2], grid.getAbsoluteY() + out[1]};
        }

        @Override
        public int cornerFlag(String threadId) {
            int[] at = cell(threadId);
            int r = at.length < 2 ? -1 : SheetData.viewRow(grid, at[0]);
            if (r < 0) {
                return 0;
            }
            int[] out = new int[4];
            grid.getCellBounds(r, at[1], out);
            // a quarter of the cell's short side, so it stays above the value's line
            return Math.max(4, Math.min(8, Math.min(out[2], out[3]) / 4));
        }

        @Override
        public void reveal(String threadId) {
            int[] at = cell(threadId);
            if (at.length >= 2) {
                grid.setSelectedCell(at[0], at[1]);
            }
        }
    }

    // a thread kept as a flat list of comments with a root and replies, for Slides and Draw
    abstract static class Flat<C> extends Base {
        Flat(PartEditor editor) {
            super(editor);
        }

        abstract List<C> all();

        abstract void store(List<C> list);

        abstract String id(C c);

        abstract String parent(C c);

        abstract boolean resolved(C c);

        abstract Entry entry(C c);

        abstract String anchor(C c);

        abstract C copy(C c, boolean resolved);

        abstract C reply(C root, String id, String text);

        @Override
        public List<Thread> threads() {
            List<Thread> out = new ArrayList<Thread>();
            List<C> all = all();
            for (C c : all) {
                if (parent(c) != null) {
                    continue;
                }
                List<Entry> es = new ArrayList<Entry>();
                es.add(entry(c));
                for (C r : all) {
                    if (id(c).equals(parent(r))) {
                        es.add(entry(r));
                    }
                }
                out.add(new Thread(id(c), anchor(c), resolved(c), es));
            }
            return out;
        }

        final C rootOf(String threadId) {
            for (C c : all()) {
                if (id(c).equals(threadId) && parent(c) == null) {
                    return c;
                }
            }
            return null;
        }

        @Override
        public boolean reply(String threadId, String text) {
            C root = threadId == null ? null : rootOf(threadId);
            if (root == null) {
                return false;
            }
            List<C> l = new ArrayList<C>(all());
            l.add(reply(root, newId("c"), text));
            store(l);
            fire();
            return true;
        }

        @Override
        public boolean setResolved(String threadId, boolean resolved) {
            C root = threadId == null ? null : rootOf(threadId);
            if (root == null) {
                return false;
            }
            List<C> l = new ArrayList<C>(all());
            l.set(l.indexOf(root), copy(root, resolved));
            store(l);
            fire();
            return true;
        }

        @Override
        public boolean delete(String threadId) {
            if (threadId == null || rootOf(threadId) == null) {
                return false;
            }
            List<C> l = new ArrayList<C>();
            for (C c : all()) {
                if (!threadId.equals(id(c)) && !threadId.equals(parent(c))) {
                    l.add(c);
                }
            }
            store(l);
            fire();
            return true;
        }
    }

    // ---- Slides: comments on a slide or one of its elements ----
    static final class Slides extends Flat<SlideComment> {
        private final SlideView view;
        private final PartEditor editor;

        Slides(PartEditor editor, SlideView view) {
            super(editor);
            this.editor = editor;
            this.view = view;
            view.addSelectionListener(e -> fire());
        }

        private List<Slide> slides() {
            return ((PartEditors.DeckEditor) editor).getModel().getPresentation().getSlides();
        }

        @Override
        List<SlideComment> all() {
            List<SlideComment> out = new ArrayList<SlideComment>();
            for (Slide s : slides()) {
                out.addAll(s.getComments());
            }
            return out;
        }

        @Override
        void store(List<SlideComment> list) {
            // each comment back on the slide it was on; a new one on the slide shown. A slide
            // whose comments change is replaced through the model, so the change is one undo
            // step, marks the deck edited, and reaches collaborators like any other edit
            PresentationModel model = ((PartEditors.DeckEditor) editor).getModel();
            List<Slide> before = new ArrayList<Slide>(slides());
            // where each comment goes, settled before the first slide is replaced
            List<List<SlideComment>> per = new ArrayList<List<SlideComment>>();
            for (Slide s : before) {
                List<SlideComment> keep = new ArrayList<SlideComment>();
                for (SlideComment c : list) {
                    if (slideOf(c) == s) { //NOPMD CompareObjectsWithEquals - the same slide object, not an equal one
                        keep.add(c);
                    }
                }
                per.add(keep);
            }
            model.beginGroup();
            try {
                for (int i = 0; i < before.size(); i++) {
                    if (!per.get(i).equals(before.get(i).getComments())) {
                        model.setSlide(i, before.get(i).withComments(per.get(i)));
                    }
                }
            } finally {
                model.endGroup();
            }
        }

        private final Map<String, Slide> placed = new java.util.HashMap<String, Slide>();

        private Slide slideOf(SlideComment c) {
            for (Slide s : slides()) {
                for (SlideComment k : s.getComments()) {
                    if (k.id.equals(c.id)) {
                        return s;
                    }
                }
            }
            if (c.parentId != null) {
                for (Slide s : slides()) {
                    for (SlideComment k : s.getComments()) {
                        if (k.id.equals(c.parentId)) {
                            return s;
                        }
                    }
                }
            }
            return placed.get(c.id);
        }

        @Override
        String id(SlideComment c) {
            return c.id;
        }

        @Override
        String parent(SlideComment c) {
            return c.parentId;
        }

        @Override
        boolean resolved(SlideComment c) {
            return c.resolved;
        }

        @Override
        Entry entry(SlideComment c) {
            return new Entry(c.id, c.author, c.date, c.text);
        }

        @Override
        String anchor(SlideComment c) {
            Slide s = slideOf(c);
            String label = "Slide " + (slides().indexOf(s) + 1);
            return c.elementId == null ? label : label + ", object";
        }

        @Override
        SlideComment copy(SlideComment c, boolean resolved) {
            return new SlideComment(c.id, c.parentId, c.author, c.date, c.text, c.elementId, c.x, c.y, resolved);
        }

        @Override
        SlideComment reply(SlideComment root, String id, String text) {
            return new SlideComment(id, root.id, author(), now(), text, root.elementId, root.x, root.y, false);
        }

        @Override
        public String target() {
            int i = view.getSlideIndex();
            if (i < 0 || i >= slides().size()) {
                return null;
            }
            return "slide " + (i + 1) + (view.getSelection() != null ? ", the selected object" : "");
        }

        @Override
        public String current() {
            int i = view.getSlideIndex();
            if (i < 0 || i >= slides().size()) {
                return null;
            }
            String sel = view.getSelection();
            String any = null;
            for (SlideComment c : slides().get(i).getComments()) {
                if (c.parentId == null) {
                    if (sel != null && sel.equals(c.elementId)) {
                        return c.id;
                    }
                    if (any == null) {
                        any = c.id;
                    }
                }
            }
            return any;
        }

        @Override
        public String add(String text) {
            int i = view.getSlideIndex();
            if (i < 0 || i >= slides().size()) {
                return null;
            }
            SlideComment c = new SlideComment(newId("c"), null, author(), now(), text, view.getSelection(), 0, 0, false);
            placed.put(c.id, slides().get(i));
            List<SlideComment> l = new ArrayList<SlideComment>(all());
            l.add(c);
            store(l);
            placed.remove(c.id);
            fire();
            return c.id;
        }

        @Override
        public int[] marker(String threadId) {
            SlideComment c = rootOf(threadId);
            if (c == null || slides().indexOf(slideOf(c)) != view.getSlideIndex()) {
                return null;
            }
            com.codename1.presentation.SlideElement e = c.elementId == null ? null : slideOf(c).find(c.elementId);
            if (e != null) {
                return view.toScreen(e.x + e.width, e.y);
            }
            return view.toScreen((float) c.x, (float) c.y);
        }

        @Override
        public void reveal(String threadId) {
            SlideComment c = rootOf(threadId);
            if (c != null) {
                Slide s = slideOf(c);
                view.setSlideIndex(slides().indexOf(s));
                if (c.elementId != null) {
                    view.setSelection(c.elementId);
                }
            }
        }
    }

    // ---- Draw: comments on the drawing or one of its nodes ----
    static final class Drawing extends Flat<ArtComment> {
        private final ArtModel model;

        private final PartEditor editor;

        Drawing(PartEditor editor, ArtModel model) {
            super(editor);
            this.editor = editor;
            this.model = model;
            model.addArtListener((m, contentChanged) -> fire());
        }

        @Override
        List<ArtComment> all() {
            return model.getDocument().getComments();
        }

        @Override
        void store(final List<ArtComment> list) {
            // through the model, so the change is one undo step and marks the drawing edited
            model.edit(() -> model.getDocument().setComments(list));
        }

        @Override
        String id(ArtComment c) {
            return c.id;
        }

        @Override
        String parent(ArtComment c) {
            return c.parentId;
        }

        @Override
        boolean resolved(ArtComment c) {
            return c.resolved;
        }

        @Override
        Entry entry(ArtComment c) {
            return new Entry(c.id, c.author, c.date, c.text);
        }

        @Override
        String anchor(ArtComment c) {
            ArtNode n = c.nodeId == null ? null : model.getDocument().findById(c.nodeId);
            if (n == null) {
                return "Drawing";
            }
            String name = n.getName();
            return name == null || name.length() == 0 ? "Object" : name;
        }

        @Override
        ArtComment copy(ArtComment c, boolean resolved) {
            return new ArtComment(c.id, c.parentId, c.author, c.date, c.text, c.nodeId, c.x, c.y, resolved);
        }

        @Override
        ArtComment reply(ArtComment root, String id, String text) {
            return new ArtComment(id, root.id, author(), now(), text, root.nodeId, root.x, root.y, false);
        }

        @Override
        public String target() {
            ArtNode n = model.getSelected();
            return n == null ? "the drawing" : "the selected object";
        }

        @Override
        public String current() {
            ArtNode n = model.getSelected();
            String any = null;
            for (ArtComment c : all()) {
                if (c.parentId == null) {
                    if (n != null && n.getId() != null && n.getId().equals(c.nodeId)) {
                        return c.id;
                    }
                    if (any == null && n == null) {
                        any = c.id;
                    }
                }
            }
            return any;
        }

        @Override
        public String add(String text) {
            ArtNode n = model.getSelected();
            ArtComment c = new ArtComment(newId("c"), null, author(), now(), text, n == null ? null : n.getId(), 0, 0,
                    false);
            List<ArtComment> l = new ArrayList<ArtComment>(all());
            l.add(c);
            store(l);
            fire();
            return c.id;
        }

        @Override
        public int[] marker(String threadId) {
            ArtComment c = rootOf(threadId);
            com.codename1.art.ArtView v = ((PartEditors.DrawingEditor) editor).getEditor().getView();
            if (c == null || v == null) {
                return null;
            }
            ArtNode n = c.nodeId == null ? null : model.getDocument().findById(c.nodeId);
            double[] b = n == null ? null : v.viewBounds(n);
            if (b != null) {
                return new int[] {v.getAbsoluteX() + (int) (b[0] + b[2]), v.getAbsoluteY() + (int) b[1]};
            }
            com.codename1.art.Matrix m = v.getViewTransform();
            return new int[] {v.getAbsoluteX() + (int) m.mapX(c.x, c.y), v.getAbsoluteY() + (int) m.mapY(c.x, c.y)};
        }

        @Override
        public void reveal(String threadId) {
            ArtComment c = rootOf(threadId);
            if (c != null && c.nodeId != null) {
                ArtNode n = model.getDocument().findById(c.nodeId);
                if (n != null) {
                    model.select(n, false);
                }
            }
        }
    }
}
