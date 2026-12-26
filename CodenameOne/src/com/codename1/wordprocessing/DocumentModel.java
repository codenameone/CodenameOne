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
package com.codename1.wordprocessing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The editable state behind a document view: the current immutable `Document`, its listeners
/// and its undo history.
///
/// Every change replaces the whole document, so undo is a stack of earlier documents, and since
/// a new document shares its unchanged blocks with the old one the history stays small. Edits
/// that belong together (the letters of one typed word) are joined with `beginGroup`/`endGroup`
/// into one undo step.
///
/// ```java
/// DocumentModel model = new DocumentModel(new Document());
/// model.addDocumentListener(new DocumentListener() {
///     public void documentChanged(DocumentModel m, Document before, Document after) {
///         Log.p("now " + after.size() + " blocks");
///     }
/// });
/// model.insertBlock(model.size(), new Paragraph(model.newId('p'), RichText.of("The end")));
/// model.undo();
/// ```
public class DocumentModel {
    private String idSuffix = "";
    private Document document;
    private final List<DocumentListener> listeners = new ArrayList<DocumentListener>();
    private final List<Document> undo = new ArrayList<Document>();
    private final List<Document> redo = new ArrayList<Document>();
    // the edit state each undo and redo entry restores, parallel to the two stacks
    private final List<Integer> undoStates = new ArrayList<Integer>();
    private final List<Integer> redoStates = new ArrayList<Integer>();
    private int editState;
    private int editStateCounter;
    private int undoLimit = 200;
    private int groupDepth;
    private boolean groupRecorded;
    private String typing;
    // while set, a setDocument continuing the same run of typing joins the previous undo step
    private String typingRun;
    private String author = "";
    private Revision insertion;
    private boolean autoRecalculate = true;
    private BlockFilter blockFilter;

    /// A model holding a new empty document.
    public DocumentModel() {
        this(new Document());
    }

    /// A model holding a document.
    ///
    /// #### Parameters
    ///
    /// - `document`: the initial document
    public DocumentModel(Document document) {
        if (document == null) {
            throw new IllegalArgumentException("document");
        }
        this.document = document;
    }

    /// The current document.
    ///
    /// #### Returns
    ///
    /// the document
    public Document getDocument() {
        return document;
    }

    /// Replaces the document as one undoable edit and notifies the listeners. Setting an equal
    /// document does nothing.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new document
    public void setDocument(Document value) {
        if (value == null) {
            throw new IllegalArgumentException("document");
        }
        Document next = recalculated(value);
        if (next.equals(document) && next.nextId == document.nextId) {
            return;
        }
        if (typingRun != null && typingRun.equals(typing) && !undo.isEmpty()) {
            // the next keystroke of the same run: no new undo step
            redo.clear();
            redoStates.clear();
            replace(next);
            return;
        }
        if (groupDepth == 0 || !groupRecorded) {
            push(undo, undoStates, document);
            groupRecorded = groupDepth > 0;
        }
        redo.clear();
        redoStates.clear();
        typing = typingRun;
        replace(next);
    }

    /// Replaces the document with an undo step even when `next` equals the current document,
    /// for a change equality does not see (a tracked formatting record).
    private void recordStep(Document next) {
        if (groupDepth == 0 || !groupRecorded) {
            push(undo, undoStates, document);
            groupRecorded = groupDepth > 0;
        }
        redo.clear();
        redoStates.clear();
        replace(next);
    }

    /// Whether table formulas are calculated again after every edit.
    ///
    /// #### Returns
    ///
    /// true by default
    public boolean isAutoRecalculate() {
        return autoRecalculate;
    }

    /// Calculates table formulas again after every edit, so a formula field always shows the
    /// value of the cells it reads; or leaves them as they are until `TableSheets.recalculate`.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to calculate after every edit
    public void setAutoRecalculate(boolean value) {
        autoRecalculate = value;
    }

    private Document recalculated(Document value) {
        Document d = filtered(value);
        return autoRecalculate ? TableSheets.recalculate(d) : d;
    }

    /// The block filter, or null.
    ///
    /// #### Returns
    ///
    /// the filter set with `setBlockFilter`
    public BlockFilter getBlockFilter() {
        return blockFilter;
    }

    /// Passes every block an edit adds or changes through a filter before the model keeps it,
    /// such as a `MarkupProfile` that keeps a document inside what Markdown can hold.
    ///
    /// The filter sees the top-level blocks of each document given to `setDocument` and of each
    /// edit the model makes itself, except blocks equal to the current block with the same id,
    /// so untouched blocks are never rewritten. A block it returns with a different id gets the
    /// original id back; a null return removes the block. Headers and footers are not filtered.
    ///
    /// Undo, redo and `reset` do not pass through the filter: undo and redo restore documents
    /// the model already held, which were filtered when they were made (or predate the filter,
    /// and undoing to them should restore them exactly), and `reset` loads a file as it is.
    /// Installing a filter does not change the current document; filter it explicitly, for
    /// instance with `MarkupProfile.conform`, if that is wanted.
    ///
    /// #### Parameters
    ///
    /// - `filter`: the filter, or null for none
    public void setBlockFilter(BlockFilter filter) {
        blockFilter = filter;
    }

    private Document filtered(Document value) {
        if (blockFilter == null) {
            return value;
        }
        Map<String, Block> current = new HashMap<String, Block>();
        for (Block b : document.blocks) {
            current.put(b.id(), b);
        }
        List<Block> out = new ArrayList<Block>(value.blocks.size());
        boolean changed = false;
        for (Block b : value.blocks) {
            Block old = current.get(b.id());
            if (old == b || b.equals(old)) { //NOPMD CompareObjectsWithEquals - identity is the unchanged-block fast path
                out.add(b);
                continue;
            }
            Block f = blockFilter.filter(b);
            if (f != null && !f.id().equals(b.id())) {
                f = f.withId(b.id());
            }
            changed |= f != b; //NOPMD CompareObjectsWithEquals - identity is the unchanged-block fast path
            if (f != null) {
                out.add(f);
            }
        }
        return changed ? value.withBlocks(out) : value;
    }

    /// Replaces the document and forgets the history, as when a different file is opened.
    ///
    /// #### Parameters
    ///
    /// - `value`: the new document
    public void reset(Document value) {
        if (value == null) {
            throw new IllegalArgumentException("document");
        }
        undo.clear();
        undoStates.clear();
        redo.clear();
        redoStates.clear();
        typing = null;
        replace(value);
    }

    private void replace(Document value) {
        replace(value, ++editStateCounter);
    }

    private void replace(Document value, int state) {
        editState = state;
        Document before = document;
        document = value;
        DocumentListener[] l = listeners.toArray(new DocumentListener[listeners.size()]);
        for (DocumentListener listener : l) {
            listener.documentChanged(this, before, value);
        }
    }

    private void push(List<Document> stack, List<Integer> states, Document d) {
        stack.add(d);
        states.add(Integer.valueOf(editState));
        while (stack.size() > undoLimit) {
            stack.remove(0);
            states.remove(0);
        }
    }

    /// Starts joining edits into one undo step. Groups nest; the step ends with the outermost
    /// `endGroup`.
    public void beginGroup() {
        if (groupDepth == 0) {
            groupRecorded = false;
        }
        groupDepth++;
    }

    /// Marks the edits that follow, until it is called again with null, as one keystroke of a
    /// run of typing: whole-document edits of the same run join one undo step, as typing in
    /// the body does. Used by edits that rewrite a story outside the body, such as a header.
    ///
    /// #### Parameters
    ///
    /// - `run`: names the run, such as the story and paragraph typed into; null ends the marking
    void setTypingRun(String run) {
        typingRun = run;
    }

    /// Ends a group started by `beginGroup`.
    public void endGroup() {
        if (groupDepth == 0) {
            throw new IllegalStateException("endGroup without beginGroup");
        }
        groupDepth--;
    }

    /// Identifies the content's place in the undo history. Every edit gives a new value, and
    /// undo and redo give back the value the content had then, so a host that remembers the
    /// value when it saves knows the content is back to what it saved when the two are equal.
    ///
    /// #### Returns
    ///
    /// the current edit state
    public int getEditState() {
        return editState;
    }

    /// Whether `undo` would do anything.
    ///
    /// #### Returns
    ///
    /// true when there is history
    public boolean canUndo() {
        return !undo.isEmpty();
    }

    /// Whether `redo` would do anything.
    ///
    /// #### Returns
    ///
    /// true after an undo with no edit since
    public boolean canRedo() {
        return !redo.isEmpty();
    }

    /// Restores the document before the last edit.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to undo
    public boolean undo() {
        if (undo.isEmpty()) {
            return false;
        }
        push(redo, redoStates, document);
        typing = null;
        replace(undo.remove(undo.size() - 1), undoStates.remove(undoStates.size() - 1).intValue());
        return true;
    }

    /// Re-applies the last undone edit.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to redo
    public boolean redo() {
        if (redo.isEmpty()) {
            return false;
        }
        push(undo, undoStates, document);
        typing = null;
        replace(redo.remove(redo.size() - 1), redoStates.remove(redoStates.size() - 1).intValue());
        return true;
    }

    /// Sets how many undo steps are kept.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the step count, at least one
    public void setUndoLimit(int limit) {
        undoLimit = Math.max(1, limit);
        while (undo.size() > undoLimit) {
            undo.remove(0);
            undoStates.remove(0);
        }
    }

    /// Adds a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void addDocumentListener(DocumentListener l) {
        listeners.add(l);
    }

    /// Removes a listener.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public void removeDocumentListener(DocumentListener l) {
        listeners.remove(l);
    }

    /// Appends `suffix` to every id this model issues from now on. Two models editing
    /// copies of one document concurrently (collaborators, each on their own device)
    /// issue ids from the same counter; giving each a different suffix keeps a
    /// paragraph one of them adds from taking the id of one the other adds.
    ///
    /// #### Parameters
    ///
    /// - `suffix`: the suffix, or null for none
    public void setIdSuffix(String suffix) {
        idSuffix = suffix == null ? "" : suffix;
    }

    /// A fresh block id, reserved so the next call returns another.
    ///
    /// #### Parameters
    ///
    /// - `prefix`: `p` for a paragraph, `t` for a table, `i` for a picture
    ///
    /// #### Returns
    ///
    /// the id
    public String newId(char prefix) {
        String id = document.newId(prefix) + idSuffix;
        // Reserving an id is not an edit: it changes nothing a user could undo.
        document = document.withNextId(document.nextId + 1);
        return id;
    }

    /// The number of top-level blocks.
    ///
    /// #### Returns
    ///
    /// the block count
    public int size() {
        return document.size();
    }

    /// One top-level block.
    ///
    /// #### Parameters
    ///
    /// - `index`: from zero
    ///
    /// #### Returns
    ///
    /// the block
    public Block getBlock(int index) {
        return document.get(index);
    }

    /// Replaces a block, as one undoable edit.
    ///
    /// #### Parameters
    ///
    /// - `index`: the block to replace
    ///
    /// - `block`: its replacement
    public void setBlock(int index, Block block) {
        setDocument(document.withBlock(index, block));
    }

    /// Inserts a block, as one undoable edit.
    ///
    /// #### Parameters
    ///
    /// - `index`: where, 0 to `size()`
    ///
    /// - `block`: the new block
    public void insertBlock(int index, Block block) {
        setDocument(document.insert(index, block));
    }

    /// Removes a block, as one undoable edit.
    ///
    /// #### Parameters
    ///
    /// - `index`: the block to remove
    public void removeBlock(int index) {
        setDocument(document.remove(index));
    }

    // ------------------------------------------------------------------ finding paragraphs

    /// A paragraph anywhere in the document: the body, table cells or notes.
    ///
    /// #### Parameters
    ///
    /// - `id`: the paragraph id
    ///
    /// #### Returns
    ///
    /// the paragraph, or null
    public Paragraph findParagraph(String id) {
        return find(document.blocks, id);
    }

    /// The text between two positions, across paragraphs and table cells: each paragraph
    /// boundary is a newline. What a comment pane quotes for the text a comment is on.
    ///
    /// #### Parameters
    ///
    /// - `from`: where the range starts
    /// - `to`: where it ends, exclusive
    ///
    /// #### Returns
    ///
    /// the characters, empty when either position names no paragraph or the end comes first
    public String textBetween(TextPosition from, TextPosition to) {
        if (from == null || to == null) {
            return "";
        }
        if (from.paragraphId.equals(to.paragraphId)) {
            Paragraph p = findParagraph(from.paragraphId);
            return p == null ? "" : slice(p.text.plainText(), from.offset, to.offset);
        }
        List<Paragraph> flat = new ArrayList<Paragraph>();
        flatten(document.blocks, flat);
        StringBuilder b = new StringBuilder();
        boolean in = false;
        for (Paragraph p : flat) {
            String t = p.text.plainText();
            if (!in && p.id.equals(from.paragraphId)) {
                in = true;
                b.append(slice(t, from.offset, t.length()));
            } else if (in && p.id.equals(to.paragraphId)) {
                return b.append('\n').append(slice(t, 0, to.offset)).toString();
            } else if (in) {
                b.append('\n').append(t);
            }
        }
        return "";
    }

    private static String slice(String t, int a, int z) {
        int s = Math.max(0, Math.min(a, t.length()));
        int e = Math.max(s, Math.min(z, t.length()));
        return t.substring(s, e);
    }

    // the paragraphs of the body in reading order, table cells row by row
    private static void flatten(List<Block> blocks, List<Paragraph> out) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                out.add((Paragraph) b);
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        flatten(t.cell(r, c), out);
                    }
                }
            }
        }
    }

    private static Paragraph find(List<Block> blocks, String id) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                if (p.id.equals(id)) {
                    return p;
                }
                for (int i = 0; i < p.text.length(); i++) {
                    Inline o = p.text.objectAt(i);
                    if (o instanceof Note) {
                        Paragraph q = find(((Note) o).blocks, id);
                        if (q != null) {
                            return q;
                        }
                    }
                }
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        Paragraph q = find(t.cell(r, c), id);
                        if (q != null) {
                            return q;
                        }
                    }
                }
            }
        }
        return null;
    }

    /// Whether a paragraph lies in a protected section ([SectionBreak#isProtected()]). The
    /// text edits of this model leave such a paragraph unchanged.
    ///
    /// #### Parameters
    ///
    /// - `paragraphId`: the paragraph, at the top level or in a top-level table
    ///
    /// #### Returns
    ///
    /// true when protected
    public boolean isProtected(String paragraphId) {
        String table = tableOf(paragraphId);
        String target = table != null ? table : paragraphId;
        boolean on = false;
        for (Block b : document.blocks) {
            if (b instanceof SectionBreak) {
                // a linked sub-document's content is the file's, so it is locked like a
                // protected section until it is unlinked
                on = ((SectionBreak) b).isProtected() || ((SectionBreak) b).getSubDocument() != null;
            } else if (b.id().equals(target)) {
                return on;
            }
        }
        return false;
    }

    /// The section break that opened the section a top-level block is in.
    ///
    /// #### Parameters
    ///
    /// - `blockId`: the block
    ///
    /// #### Returns
    ///
    /// the break, or null for the first section or an unknown block
    public SectionBreak sectionOf(String blockId) {
        SectionBreak on = null;
        for (Block b : document.blocks) {
            if (b instanceof SectionBreak) {
                on = (SectionBreak) b;
            } else if (b.id().equals(blockId)) {
                return on;
            }
        }
        return null;
    }

    /// The id of the top-level table a paragraph is in, for opening a `TableBinding` on the
    /// table under the caret.
    ///
    /// #### Parameters
    ///
    /// - `paragraphId`: the paragraph
    ///
    /// #### Returns
    ///
    /// the table id, or null when the paragraph is not in a table
    public String tableOf(String paragraphId) {
        for (Block b : document.blocks) {
            if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        if (find(t.cell(r, c), paragraphId) != null) {
                            return t.id;
                        }
                    }
                }
            }
        }
        return null;
    }

    /// Changes the block list holding a paragraph.
    interface ListEdit {
        List<Block> apply(List<Block> list, int index);
    }

    /// Applies an edit to the list that holds a paragraph, wherever it is, rebuilding only the
    /// blocks on the way to it.
    static List<Block> editList(List<Block> blocks, String id, ListEdit edit) {
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                if (p.id.equals(id)) {
                    return edit.apply(new ArrayList<Block>(blocks), i);
                }
                for (int k = 0; k < p.text.length(); k++) {
                    Inline o = p.text.objectAt(k);
                    if (o instanceof Note) {
                        Note n = (Note) o;
                        List<Block> inner = editList(n.blocks, id, edit);
                        if (inner != null) {
                            List<Block> out = new ArrayList<Block>(blocks);
                            out.set(i, p.withText(p.text.withObject(k,
                                    new Note(n.id, n.kind, n.mark, inner))));
                            return out;
                        }
                    }
                }
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        List<Block> inner = editList(t.cell(r, c), id, edit);
                        if (inner != null) {
                            List<Block> out = new ArrayList<Block>(blocks);
                            out.set(i, withCell(t, r, c, inner));
                            return out;
                        }
                    }
                }
            }
        }
        return null;
    }

    static Table withCell(Table t, int row, int column, List<Block> cell) {
        // the table's own copy keeps everything else about it, column widths included
        return t.withCell(row, column, cell);
    }

    private Document withList(String id, ListEdit e) {
        List<Block> out = editList(document.blocks, id, e);
        if (out == null) {
            throw new IllegalArgumentException("No paragraph " + id);
        }
        return document.withBlocks(out);
    }

    /// Replaces a paragraph, wherever it is, by one with the same id.
    ///
    /// #### Parameters
    ///
    /// - `p`: the new paragraph
    public void replaceParagraph(final Paragraph p) {
        if (isProtected(p.id)) {
            return;
        }
        setDocument(withList(p.id, new SetAt(p)));
    }

    // ------------------------------------------------------------------ text edits

    /// Inserts text at a position, as typing does.
    ///
    /// #### Parameters
    ///
    /// - `at`: where
    ///
    /// - `text`: the text; a line break inserts a soft break within the paragraph
    ///
    /// - `style`: its style, or null to continue the style before the position
    ///
    /// #### Returns
    ///
    /// the position after the inserted text
    public TextPosition insertText(TextPosition at, String text, TextStyle style) {
        if (isProtected(at.paragraphId)) {
            return at;
        }
        Paragraph p = paragraph(at);
        int offset = clamp(at.offset, p);
        TextStyle s = style != null ? style : typingStyle(p, offset);
        if (document.trackChanges) {
            // one revision per run of typing, so each can be accepted or rejected alone
            if (insertion == null || !("type:" + p.id).equals(typing)) {
                insertion = new Revision(newId('r'), Revision.INSERT, author, null);
            }
            s = s.withRevision(insertion);
        }
        RichText t = p.text.insert(offset, RichText.of(text, s));
        boolean wordEnd = text.indexOf(' ') >= 0 || text.indexOf('\n') >= 0 || text.length() > 1;
        replace(p.withText(t), wordEnd ? null : "type:" + p.id, Anchors.inserted(p.id, offset, text.length()));
        if (wordEnd) {
            typing = null;
        }
        return new TextPosition(p.id, offset + text.length());
    }

    /// Inserts an inline object: a picture, a component, a field or a note.
    ///
    /// #### Parameters
    ///
    /// - `at`: where
    ///
    /// - `object`: the object
    ///
    /// #### Returns
    ///
    /// the position after it
    public TextPosition insertObject(TextPosition at, Inline object) {
        if (isProtected(at.paragraphId)) {
            return at;
        }
        Paragraph p = paragraph(at);
        int offset = clamp(at.offset, p);
        TextStyle s = typingStyle(p, offset);
        if (document.trackChanges) {
            s = s.withRevision(new Revision(newId('r'), Revision.INSERT, author, null));
        }
        RichText t = p.text.insert(offset, RichText.of(object, s));
        replace(p.withText(t), null, Anchors.inserted(p.id, offset, 1));
        return new TextPosition(p.id, offset + 1);
    }

    /// The style typing at a position continues: that of the character before it, without a
    /// link or a revision.
    ///
    /// #### Parameters
    ///
    /// - `p`: the paragraph
    ///
    /// - `offset`: the position
    ///
    /// #### Returns
    ///
    /// the style
    public static TextStyle typingStyle(Paragraph p, int offset) {
        if (p.text.isEmpty()) {
            return TextStyle.DEFAULT;
        }
        TextStyle s = p.text.styleAt(Math.max(0, Math.min(p.text.length() - 1, offset - 1)));
        s = s.withLink(null).withRevision(null);
        // a symbol glyph's bit stays on the glyph: what is typed after it is text
        return s.has(TextStyle.SYMBOL) ? s.withEffect(TextStyle.SYMBOL, false) : s;
    }

    /// Deletes the text between two positions, which may lie in different paragraphs of the
    /// same block list; the paragraphs between them go, and the last one's remaining text joins
    /// the first.
    ///
    /// #### Parameters
    ///
    /// - `from`: one end
    ///
    /// - `to`: the other end
    ///
    /// #### Returns
    ///
    /// the position where the deleted text was
    public TextPosition delete(TextPosition from, TextPosition to) {
        if (isProtected(from.paragraphId) || isProtected(to.paragraphId)) {
            return order(from, to)[0];
        }
        final TextPosition[] ends = order(from, to);
        final Paragraph a = paragraph(ends[0]);
        final int start = clamp(ends[0].offset, a);
        if (document.trackChanges) {
            trackedDelete(ends);
            return new TextPosition(a.id, start);
        }
        if (ends[0].paragraphId.equals(ends[1].paragraphId)) {
            int end = clamp(ends[1].offset, a);
            if (end > start) {
                replace(a.withText(a.text.delete(start, end)), null,
                        Anchors.deleted(a.id, start, a.id, end));
            }
            return new TextPosition(a.id, start);
        }
        final Paragraph b = paragraph(ends[1]);
        final int end = clamp(ends[1].offset, b);
        setDocument(Anchors.apply(withList(a.id, new JoinRange(a, start, b, end)),
                Anchors.deleted(a.id, start, b.id, end), a.id, start));
        typing = null;
        return new TextPosition(a.id, start);
    }

    /// Splits a paragraph in two at a position, as pressing Enter does. The new paragraph keeps
    /// the old one's formatting, except that a heading is followed by a normal paragraph.
    ///
    /// #### Parameters
    ///
    /// - `at`: where
    ///
    /// #### Returns
    ///
    /// the position at the start of the new paragraph
    public TextPosition splitParagraph(TextPosition at) {
        if (isProtected(at.paragraphId)) {
            return at;
        }
        final Paragraph p = paragraph(at);
        final int offset = clamp(at.offset, p);
        final String id = nextId();
        setDocument(Anchors.apply(withList(p.id, new Split(p, offset, id)).withNextId(document.nextId + 1),
                Anchors.split(p.id, offset, id), p.id, offset));
        typing = null;
        return new TextPosition(id, 0);
    }

    /// Joins a paragraph to the one before it in its block list, as Backspace at its start
    /// does.
    ///
    /// #### Parameters
    ///
    /// - `paragraphId`: the paragraph
    ///
    /// #### Returns
    ///
    /// the position at the join, or null when there is no paragraph before it to join
    public TextPosition joinWithPrevious(final String paragraphId) {
        if (isProtected(paragraphId)) {
            return null;
        }
        JoinPrevious join = new JoinPrevious();
        List<Block> out = editList(document.blocks, paragraphId, join);
        if (out == null || join.result == null) {
            return null;
        }
        setDocument(Anchors.apply(document.withBlocks(out),
                Anchors.joined(paragraphId, join.result.paragraphId, join.result.offset),
                join.result.paragraphId, join.result.offset));
        typing = null;
        return join.result;
    }

    /// Changes the character style of the text between two positions in one paragraph.
    ///
    /// #### Parameters
    ///
    /// - `from`: one end
    ///
    /// - `to`: the other end, in the same paragraph
    ///
    /// - `mapper`: computes each run's new style
    public void restyle(TextPosition from, TextPosition to, RichText.StyleMapper mapper) {
        if (isProtected(from.paragraphId)) {
            return;
        }
        TextPosition[] ends = order(from, to);
        if (!ends[0].paragraphId.equals(ends[1].paragraphId)) {
            throw new IllegalArgumentException("Both ends must be in one paragraph");
        }
        Paragraph p = paragraph(ends[0]);
        int a = clamp(ends[0].offset, p);
        int b = clamp(ends[1].offset, p);
        if (b > a) {
            replace(p.withText(p.text.restyle(a, b, mapper)), null);
            typing = null;
        }
    }

    // ------------------------------------------------------------------ revisions

    /// The author recorded on tracked changes and new comments.
    ///
    /// #### Parameters
    ///
    /// - `value`: the author's name
    public void setAuthor(String value) {
        author = value == null ? "" : value;
        insertion = null;
    }

    /// The author recorded on tracked changes and new comments.
    ///
    /// #### Returns
    ///
    /// the name, possibly empty
    public String getAuthor() {
        return author;
    }

    /// Turns change tracking on or off. While it is on, inserted text is marked as an
    /// insertion and deleted text stays in the document marked as a deletion, until the
    /// revisions are accepted or rejected.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to track changes
    public void setTrackChanges(boolean value) {
        if (value != document.trackChanges) {
            setDocument(document.withTrackChanges(value));
        }
    }

    private void trackedDelete(TextPosition[] ends) {
        List<String> order = new ArrayList<String>();
        collectIds(document.blocks, order);
        int ia = order.indexOf(ends[0].paragraphId);
        int ib = order.indexOf(ends[1].paragraphId);
        Revision del = new Revision(newId('r'), Revision.DELETE, author, null);
        beginGroup();
        try {
            for (int i = ia; i <= ib && i >= 0; i++) {
                Paragraph p = findParagraph(order.get(i));
                int a = i == ia ? clamp(ends[0].offset, p) : 0;
                int b = i == ib ? clamp(ends[1].offset, p) : p.text.length();
                boolean[] removed = new boolean[p.text.length()];
                RichText t = markDeleted(p.text, a, b, del, removed);
                if (!t.equals(p.text)) {
                    replace(p.withText(t), null, Anchors.removed(p.id, removed));
                }
            }
        } finally {
            endGroup();
        }
        typing = null;
    }

    /// Marks a range deleted: text inserted under tracking simply goes, other text is kept
    /// marked as a deletion.
    private static RichText markDeleted(RichText text, int start, int end, Revision del,
            boolean[] removed) {
        RichText t = text;
        for (int i = end - 1; i >= start; i--) {
            Revision r = t.styleAt(i).revision;
            if (r != null && !r.isDeletion() && r.author.equals(del.author)) {
                // taking back one's own pending insertion leaves no trace, as in Word
                t = t.delete(i, i + 1);
                removed[i] = true;
            } else if (r == null || !r.isDeletion()) {
                // someone else's insertion is marked deleted, so the deletion can be
                // rejected; a character holds one revision, so rejecting it then
                // restores the text as accepted
                t = t.restyle(i, i + 1, new SetRevision(del));
            }
        }
        return t;
    }

    private static final class SetRevision implements RichText.StyleMapper {
        private final Revision revision;

        SetRevision(Revision revision) {
            this.revision = revision;
        }

        @Override
        public TextStyle map(TextStyle s) {
            return s.withRevision(revision);
        }
    }

    /// Accepts tracked changes: insertions become ordinary text and deleted text goes.
    ///
    /// #### Parameters
    ///
    /// - `revisionId`: the revision to accept, or null for all of them
    ///
    /// #### Returns
    ///
    /// the number of characters changed
    public int acceptRevisions(String revisionId) {
        return resolveRevisions(revisionId, true);
    }

    /// Rejects tracked changes: inserted text goes and deletions become ordinary text again.
    ///
    /// #### Parameters
    ///
    /// - `revisionId`: the revision to reject, or null for all of them
    ///
    /// #### Returns
    ///
    /// the number of characters changed
    public int rejectRevisions(String revisionId) {
        return resolveRevisions(revisionId, false);
    }

    private int resolveRevisions(String revisionId, boolean accept) {
        List<String> ids = new ArrayList<String>();
        collectIds(document.blocks, ids);
        // a deletion that spans a paragraph break takes the break too: accepted, the
        // paragraphs on both sides become one, as they would had it not been tracked. A break
        // counts as deleted when the characters on both sides of it carry the same deletion;
        // one delete is one revision, so that holds exactly for the breaks inside its range
        List<String> joins = new ArrayList<String>();
        if (accept) {
            for (int k = 1; k < ids.size(); k++) {
                RichText before = findParagraph(ids.get(k - 1)).text;
                RichText after = findParagraph(ids.get(k)).text;
                if (before.length() == 0 || after.length() == 0) {
                    continue;
                }
                Revision end = before.styleAt(before.length() - 1).revision;
                Revision start = after.styleAt(0).revision;
                if (end != null && start != null && end.isDeletion() && end.id.equals(start.id)
                        && (revisionId == null || revisionId.equals(end.id))) {
                    joins.add(ids.get(k));
                }
            }
        }
        int changed = 0;
        beginGroup();
        try {
            for (String id : ids) {
                Paragraph p = findParagraph(id);
                Paragraph resolved = resolveFormat(p, revisionId, accept);
                if (resolved != p) { //NOPMD CompareObjectsWithEquals - identity says resolveFormat changed nothing
                    changed += Math.max(1, p.text.length());
                    replace(resolved, null);
                    if (findParagraph(id).formatChange().length() > 0) {
                        // only the record went, which paragraph equality does not see, so
                        // setDocument took no undo step for it: take one here, so undo brings
                        // the record back
                        recordStep(withList(id, new SetAt(resolved)));
                    }
                    p = findParagraph(id);
                }
                RichText t = p.text;
                for (int r = 0; r < t.runCount(); r++) {
                    if (formatMatches(t.runStyle(r).formatChange, revisionId)) {
                        changed += Math.max(1, t.runText(r).length());
                    }
                }
                t = t.restyle(0, t.length(), new ResolveFormat(revisionId, accept));
                boolean[] removed = new boolean[t.length()];
                for (int i = t.length() - 1; i >= 0; i--) {
                    Revision r = t.styleAt(i).revision;
                    if (r == null) {
                        continue;
                    }
                    Revision outer = r.move != null && !r.move.isMove() ? r.move : null;
                    if (outer != null) {
                        // a deleted insertion: the deletion accepted, or the insertion
                        // rejected, takes the text; otherwise the other one is left
                        boolean innerHit = revisionId == null || revisionId.equals(r.id);
                        boolean outerHit = revisionId == null || revisionId.equals(outer.id);
                        if (!innerHit && !outerHit) {
                            continue;
                        }
                        changed++;
                        if (accept ? innerHit : outerHit) {
                            t = t.delete(i, i + 1);
                            removed[i] = true;
                        } else {
                            t = t.restyle(i, i + 1, new SetRevision(accept
                                    ? new Revision(r.id, r.kind, r.author, r.date) : outer));
                        }
                        continue;
                    }
                    if (revisionId != null && !revisionId.equals(r.id)) {
                        continue;
                    }
                    changed++;
                    if (Revision.PROPERTY_CHANGE.equals(r.kind)) {
                        // a formatting change keeps its text either way: accepted, the
                        // current format stays; rejected, the earlier one comes back when the
                        // run holds it (ResolveFormat above), and only the record goes
                        t = t.restyle(i, i + 1, new SetRevision(null));
                    } else if (accept == r.isDeletion()) {
                        t = t.delete(i, i + 1);
                        removed[i] = true;
                    } else {
                        t = t.restyle(i, i + 1, new SetRevision(null));
                    }
                }
                if (!t.equals(p.text)) {
                    replace(p.withText(t), null, Anchors.removed(p.id, removed));
                }
                p = findParagraph(id);
                Revision mark = markRevision(p);
                if (mark != null && (revisionId == null || revisionId.equals(mark.id))) {
                    // the paragraph mark's own insertion or deletion: the record goes, and a
                    // mark that goes with it joins the next paragraph to this one
                    changed++;
                    // source properties are not part of paragraph equality, so the step is
                    // taken here rather than left to replace, which would see no change
                    recordStep(withList(id, new SetAt(p.withSourceProps(
                            withoutMarkRevision(p.propMarkup), p.sourceList))));
                    int k = ids.indexOf(id);
                    if (accept == mark.isDeletion() && k + 1 < ids.size()
                            && !joins.contains(ids.get(k + 1))) {
                        joins.add(ids.get(k + 1));
                    }
                }
            }
            changed += resolveRowRevisions(revisionId, accept);
            changed += resolveCommentRevisions(revisionId, accept);
            for (String id : joins) {
                // null when the paragraph opens its list (a cell, a note): nothing to join
                joinWithPrevious(id);
            }
        } finally {
            endGroup();
        }
        typing = null;
        return changed;
    }

    /// Resolves comments that are themselves tracked insertions: accepted, the comment stays
    /// as an ordinary one; rejected, it goes, with the replies to it.
    private int resolveCommentRevisions(String revisionId, boolean accept) {
        int changed = 0;
        for (Comment c : new ArrayList<Comment>(document.comments)) {
            Revision r = c.revision;
            if (r == null || revisionId != null && !revisionId.equals(r.id)
                    || document.comment(c.id) == null) {
                continue;
            }
            changed++;
            if (accept) {
                List<Comment> list = new ArrayList<Comment>(document.comments);
                list.set(list.indexOf(document.comment(c.id)), document.comment(c.id).withRevision(null));
                setDocument(document.withComments(list));
            } else {
                removeComment(c.id);
            }
        }
        return changed;
    }

    /// Resolves the tracked insertion and deletion of whole rows of the body's tables: a row
    /// whose change is accepted as a deletion, or rejected as an insertion, goes (the table
    /// with it when it was the last row); otherwise only the record goes.
    private int resolveRowRevisions(String revisionId, boolean accept) {
        int changed = 0;
        for (int b = document.blocks.size() - 1; b >= 0; b--) {
            Block block = document.blocks.get(b);
            if (!(block instanceof Table)) {
                continue;
            }
            Table t = (Table) block;
            Table out = t;
            boolean drop = false;
            for (int r = t.rows() - 1; r >= 0; r--) {
                Revision rev = t.getRowRevision(r);
                if (rev == null || revisionId != null && !revisionId.equals(rev.id)) {
                    continue;
                }
                changed++;
                if (accept == rev.isDeletion()) {
                    if (out.rows() == 1) {
                        drop = true;
                    } else {
                        out = out.deleteRow(r);
                    }
                } else {
                    out = out.withRowRevision(r, null);
                }
            }
            if (!drop) {
                int[] count = new int[1];
                out = resolveCellRevisions(out, revisionId, accept, count);
                changed += count[0];
            }
            if (drop) {
                removeBlock(b);
            } else if (out != t) { //NOPMD CompareObjectsWithEquals - identity says nothing changed
                setBlock(b, out);
            }
        }
        return changed;
    }

    /// Resolves the tracked insertion and deletion of single cells and the tracked change of the
    /// table's grid. A cell accepted as deleted, or rejected as inserted, leaves its row (the
    /// cells after it move left); otherwise only its record goes. A row with merged cells cannot
    /// lose one cell alone, so there the record goes and the cell stays. A grid change rejected
    /// puts the earlier widths back when they still fit the columns.
    static Table resolveCellRevisions(Table t, String revisionId, boolean accept, int[] count) {
        Table out = t;
        for (int r = out.rows() - 1; r >= 0; r--) {
            for (int c = out.columns() - 1; c >= 0; c--) {
                Table.CellFormat f = out.cellFormat(r, c);
                Revision rev = f.getRevision();
                if (rev == null || revisionId != null && !revisionId.equals(rev.id)) {
                    continue;
                }
                count[0]++;
                if (accept == rev.isDeletion() && !rowMerged(out, r)) {
                    out = out.deleteCellShiftLeft(r, c);
                } else {
                    out = out.withCellFormat(r, c, f.withRevision(null));
                }
            }
        }
        out = resolvePropertyChanges(out, revisionId, accept, count);
        String grid = out.gridChange();
        if (grid.length() > 0 && (revisionId == null || revisionId.equals(attrValue(grid, "w:id")))) {
            count[0]++;
            if (!accept) {
                List<Float> old = new ArrayList<Float>();
                for (int i = grid.indexOf("<w:gridCol"); i >= 0; i = grid.indexOf("<w:gridCol", i + 10)) {
                    int end = grid.indexOf('>', i);
                    String w = attrValue(grid.substring(i, end < 0 ? grid.length() : end), "w:w");
                    old.add(Float.valueOf(w == null ? 0 : parseTwips(w) / 20f));
                }
                if (old.size() == out.columns()) {
                    float[] pts = new float[old.size()];
                    for (int k = 0; k < pts.length; k++) {
                        pts[k] = old.get(k).floatValue();
                    }
                    out = out.withColumnWidths(pts);
                }
            }
            out = out.withGridChange("");
        }
        return out;
    }

    /// Resolves the tracked property changes of the table (`w:tblPrChange`), its rows
    /// (`w:trPrChange`) and its cells (`w:tcPrChange`). Accepted, the record goes. Rejected,
    /// the whole earlier property set comes back, parsed by the reader as it would read it --
    /// style, look, alignment, indent, margins and shading of the table; height, header and
    /// the kept row properties (cantSplit, jc...) of a row; shading, borders, margins,
    /// alignment and direction of a cell -- and the record goes too. A row's grid before and
    /// after and a cell's span are structure, not properties, and stay as they are.
    static Table resolvePropertyChanges(Table t, String revisionId, boolean accept, int[] count) {
        Table out = t;
        String change = out.propChange();
        if (formatMatches(change, revisionId)) {
            count[0]++;
            if (!accept) {
                out = DocxReader.rejectedTable(out, change);
            }
            out = out.withPropChange("");
        }
        List<String> rows = new ArrayList<String>();
        boolean rowHit = false;
        int header = out.headerRows;
        for (int r = 0; r < out.rows(); r++) {
            String m = out.rowMarkup(r);
            int at = m.indexOf("<w:trPrChange");
            int end = at < 0 ? -1 : m.indexOf("</w:trPrChange>", at);
            if (end >= 0 && formatMatches(m.substring(at, end), revisionId)) {
                count[0]++;
                rowHit = true;
                String rec = m.substring(at, end + 15);
                m = m.substring(0, at) + m.substring(end + 15);
                if (!accept) {
                    String[] old = DocxReader.rejectedRow(rec);
                    String prefix = "";
                    if (m.startsWith("<w:tblPrEx")) {
                        int close = m.indexOf("</w:tblPrEx>");
                        int cut = close < 0 ? m.indexOf("/>") + 2 : close + 12;
                        prefix = m.substring(0, cut);
                    }
                    m = prefix + old[2];
                    out = out.withRowHeight(r, old[0].length() == 0 ? 0 : Float.parseFloat(old[0]));
                    boolean wasHeader = old[1].length() > 0;
                    // the model's header rows are a run from the top: a row joins or leaves it
                    // at its edge; elsewhere the earlier state is stated in the row's markup
                    if (wasHeader && r == header) {
                        header++;
                    } else if (!wasHeader && r == header - 1) {
                        header--;
                    } else if (wasHeader != r < header) {
                        m += wasHeader ? "<w:tblHeader/>" : "<w:tblHeader w:val=\"0\"/>";
                    }
                }
            }
            rows.add(m);
        }
        if (header != out.headerRows) {
            out = out.withHeaderRows(header);
        }
        if (rowHit) {
            out = out.withRowMarkup(rows);
        }
        for (int r = 0; r < out.rows(); r++) {
            for (int c = 0; c < out.columns(); c++) {
                Table.CellFormat f = out.cellFormat(r, c);
                if (f.docxPrChange == null || !formatMatches(f.docxPrChange, revisionId)) {
                    continue;
                }
                count[0]++;
                Table.CellFormat g = accept ? f : DocxReader.rejectedCellFormat(f, f.docxPrChange);
                out = out.withCellFormat(r, c, g.withDocxPrChange(null));
            }
        }
        return out;
    }

    private static boolean rowMerged(Table t, int row) {
        for (Table.Merge m : t.merges) {
            if (m.row <= row && row < m.row + m.rows) {
                return true;
            }
        }
        return false;
    }

    /// The value of an attribute in a start tag, or null.
    private static String attrValue(String tag, String name) {
        int i = tag.indexOf(" " + name + "=\"");
        if (i < 0) {
            return null;
        }
        int start = i + name.length() + 3;
        int end = tag.indexOf('"', start);
        return end < 0 ? null : tag.substring(start, end);
    }

    private static int parseTwips(String s) {
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9') {
                break;
            }
            v = Math.min(10000000, v * 10 + (ch - '0'));
        }
        return v;
    }

    /// The tracked insertion or deletion of the paragraph's own mark (a `w:ins` or `w:del` in
    /// the mark's run properties, kept with the paragraph's source properties), or null.
    static Revision markRevision(Paragraph p) {
        String m = p.propMarkup;
        int rpr = m.indexOf("<w:rPr>");
        if (rpr < 0) {
            return null;
        }
        int end = m.indexOf("</w:rPr>", rpr);
        for (int i = m.indexOf("<w:", rpr + 7); i >= 0 && (end < 0 || i < end);
                i = m.indexOf("<w:", i + 3)) {
            boolean ins = m.startsWith("<w:ins ", i);
            if (ins || m.startsWith("<w:del ", i)) {
                int close = m.indexOf('>', i);
                if (close < 0) {
                    return null;
                }
                String tag = m.substring(i, close);
                return new Revision(attr(tag, "w:id"), ins ? Revision.INSERT : Revision.DELETE,
                        attr(tag, "w:author"), attr(tag, "w:date"));
            }
        }
        return null;
    }

    /// The value of the attribute `name` in a start tag's text, or null.
    private static String attr(String tag, String name) {
        int i = tag.indexOf(" " + name + "=\"");
        if (i < 0) {
            return null;
        }
        int from = i + name.length() + 3;
        int end = tag.indexOf('"', from);
        return end < 0 ? null : tag.substring(from, end);
    }

    /// Paragraph source properties with the mark's tracked insertion or deletion taken out,
    /// and the mark's run properties with them when nothing else is left in them.
    static String withoutMarkRevision(String m) {
        int rpr = m.indexOf("<w:rPr>");
        if (rpr < 0) {
            return m;
        }
        int end = m.indexOf("</w:rPr>", rpr);
        String out = m;
        for (int i = m.indexOf("<w:", rpr + 7); i >= 0 && (end < 0 || i < end);
                i = m.indexOf("<w:", i + 3)) {
            if (m.startsWith("<w:ins ", i) || m.startsWith("<w:del ", i)) {
                int close = m.indexOf("/>", i);
                if (close < 0) {
                    return m;
                }
                out = m.substring(0, i) + m.substring(close + 2);
                break;
            }
        }
        int empty = out.indexOf("<w:rPr></w:rPr>");
        if (empty >= 0) {
            out = out.substring(0, empty) + out.substring(empty + "<w:rPr></w:rPr>".length());
        }
        return out;
    }

    /// Whether a tracked formatting change's markup is the one `revisionId` names (any, when
    /// null): its `w:id`.
    static boolean formatMatches(String change, String revisionId) {
        if (change.length() == 0) {
            return false;
        }
        if (revisionId == null) {
            return true;
        }
        int i = change.indexOf(" w:id=\"");
        if (i < 0) {
            return false;
        }
        int end = change.indexOf('"', i + 7);
        return end > 0 && revisionId.equals(change.substring(i + 7, end));
    }

    /// `p` with its tracked paragraph formatting change resolved: accepted, the record goes;
    /// rejected, the format it records comes back. `p` itself when it has no such change.
    private static Paragraph resolveFormat(Paragraph p, String revisionId, boolean accept) {
        if (!formatMatches(p.formatChange(), revisionId)) {
            return p;
        }
        Paragraph before = accept ? null : p.formatBefore();
        return before != null ? before : p.withFormatChange("");
    }

    /// Resolves the tracked formatting changes of runs, as resolveFormat does a paragraph's.
    private static final class ResolveFormat implements RichText.StyleMapper {
        private final String revisionId;
        private final boolean accept;

        ResolveFormat(String revisionId, boolean accept) {
            this.revisionId = revisionId;
            this.accept = accept;
        }

        @Override
        public TextStyle map(TextStyle s) {
            if (!formatMatches(s.formatChange, revisionId)) {
                return s;
            }
            TextStyle before = accept ? null : s.formatBefore();
            return before != null ? before : s.withFormatChange("");
        }
    }

    /// The distinct tracked changes in the document, in document order.
    ///
    /// #### Returns
    ///
    /// the revisions
    public List<Revision> getRevisions() {
        List<String> ids = new ArrayList<String>();
        collectIds(document.blocks, ids);
        List<Revision> out = new ArrayList<Revision>();
        for (String id : ids) {
            RichText t = findParagraph(id).text;
            for (int i = 0; i < t.runCount(); i++) {
                Revision r = t.runStyle(i).revision;
                if (r != null && !out.contains(r)) {
                    out.add(r);
                }
            }
        }
        collectPropertyChanges(document.blocks, out);
        return out;
    }

    /// Adds the tracked property changes of the tables in `blocks`, nested ones too, as
    /// `Revision.PROPERTY_CHANGE` revisions: the table's, each row's, each cell's.
    private static void collectPropertyChanges(List<Block> blocks, List<Revision> out) {
        for (Block b : blocks) {
            if (!(b instanceof Table)) {
                continue;
            }
            Table t = (Table) b;
            addPropertyChange(t.propChange(), out);
            for (int r = 0; r < t.rows(); r++) {
                String m = t.rowMarkup(r);
                int at = m.indexOf("<w:trPrChange");
                if (at >= 0) {
                    addPropertyChange(m.substring(at), out);
                }
                for (int c = 0; c < t.columns(); c++) {
                    String cell = t.cellFormat(r, c).docxPrChange;
                    if (cell != null) {
                        addPropertyChange(cell, out);
                    }
                    collectPropertyChanges(t.cell(r, c), out);
                }
            }
        }
    }

    private static void addPropertyChange(String change, List<Revision> out) {
        int end = change.indexOf('>');
        if (end < 0) {
            return;
        }
        String tag = change.substring(0, end);
        Revision r = new Revision(attrValue(tag, "w:id"), Revision.PROPERTY_CHANGE,
                attrValue(tag, "w:author"), attrValue(tag, "w:date"));
        if (!out.contains(r)) {
            out.add(r);
        }
    }

    // ------------------------------------------------------------------ comments

    /// Adds a review comment over a range, by the current author.
    ///
    /// #### Parameters
    ///
    /// - `from`: one end of the range
    ///
    /// - `to`: the other end
    ///
    /// - `text`: the comment
    ///
    /// #### Returns
    ///
    /// the new comment
    public Comment addComment(TextPosition from, TextPosition to, String text) {
        TextPosition[] ends = order(from, to);
        Comment c = new Comment(newId('c'), author, nowUtc(), text, false, ends[0].paragraphId,
                ends[0].offset, ends[1].paragraphId, ends[1].offset);
        List<Comment> list = new ArrayList<Comment>(document.comments);
        list.add(c);
        setDocument(document.withComments(list));
        typing = null;
        return c;
    }

    /// The current time as an ISO 8601 UTC date and time, which is what a comment's date holds
    /// and what DOCX `w:date` and ODT `dc:date` carry. A comment with no date shows no time in
    /// any editor, so a new one records when it was written.
    static String nowUtc() {
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        StringBuilder b = new StringBuilder();
        b.append(c.get(java.util.Calendar.YEAR)).append('-');
        pad2(b, c.get(java.util.Calendar.MONTH) + 1).append('-');
        pad2(b, c.get(java.util.Calendar.DAY_OF_MONTH)).append('T');
        pad2(b, c.get(java.util.Calendar.HOUR_OF_DAY)).append(':');
        pad2(b, c.get(java.util.Calendar.MINUTE)).append(':');
        pad2(b, c.get(java.util.Calendar.SECOND)).append('Z');
        return b.toString();
    }

    private static StringBuilder pad2(StringBuilder b, int v) {
        if (v < 10) {
            b.append('0');
        }
        return b.append(v);
    }

    /// Removes a review comment.
    ///
    /// #### Parameters
    ///
    /// - `id`: the comment's id
    ///
    /// #### Returns
    ///
    /// true when there was one
    public boolean removeComment(String id) {
        if (document.comment(id) == null) {
            return false;
        }
        // a reply cannot outlive its thread: replies to replies go too
        Set<String> gone = new HashSet<String>();
        gone.add(id);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Comment c : document.comments) {
                if (c.parentId != null && gone.contains(c.parentId) && gone.add(c.id)) {
                    grew = true;
                }
            }
        }
        List<Comment> list = new ArrayList<Comment>();
        for (Comment c : document.comments) {
            if (!gone.contains(c.id)) {
                list.add(c);
            }
        }
        setDocument(document.withComments(list));
        typing = null;
        return true;
    }

    /// Replies to a review comment, by the current author. The reply shares its parent's range.
    ///
    /// #### Parameters
    ///
    /// - `parentId`: the comment replied to
    ///
    /// - `text`: the reply
    ///
    /// #### Returns
    ///
    /// the reply, or null when there is no such comment
    public Comment replyToComment(String parentId, String text) {
        Comment parent = document.comment(parentId);
        if (parent == null) {
            return null;
        }
        Comment c = new Comment(newId('c'), author, nowUtc(), text, false, parent.startId, parent.start,
                parent.endId, parent.end, parent.id);
        List<Comment> list = new ArrayList<Comment>(document.comments);
        list.add(c);
        setDocument(document.withComments(list));
        typing = null;
        return c;
    }

    /// Marks a review comment resolved or open again.
    ///
    /// #### Parameters
    ///
    /// - `id`: the comment's id
    ///
    /// - `resolved`: the new state
    ///
    /// #### Returns
    ///
    /// true when there was such a comment
    public boolean setCommentResolved(String id, boolean resolved) {
        List<Comment> list = new ArrayList<Comment>(document.comments);
        for (int i = 0; i < list.size(); i++) {
            Comment c = list.get(i);
            if (c.id.equals(id)) {
                if (c.resolved != resolved) {
                    list.set(i, c.withResolved(resolved));
                    setDocument(document.withComments(list));
                    typing = null;
                }
                return true;
            }
        }
        return false;
    }

    /// The comments whose range holds a position.
    ///
    /// #### Parameters
    ///
    /// - `at`: the position
    ///
    /// #### Returns
    ///
    /// the comments, in document order
    public List<Comment> commentsAt(TextPosition at) {
        List<Comment> out = new ArrayList<Comment>();
        if (document.comments.isEmpty()) {
            return out;
        }
        List<String> ids = new ArrayList<String>();
        collectIds(document.blocks, ids);
        int p = ids.indexOf(at.paragraphId);
        for (Comment c : document.comments) {
            int[] r = commentRange(c, ids, p, Integer.MAX_VALUE);
            if (r != null && at.offset >= r[0] && at.offset <= r[1]) {
                out.add(c);
            }
        }
        return out;
    }

    /// The part of a comment's range inside the paragraph at an index of the document order.
    static int[] commentRange(Comment c, List<String> ids, int p, int length) {
        int s = ids.indexOf(c.startId);
        int e = ids.indexOf(c.endId);
        if (p < 0 || s < 0 || e < 0 || p < s || p > e) {
            return null;
        }
        return new int[] {p == s ? c.start : 0, p == e ? c.end : length};
    }

    private String nextId() {
        return document.newId('p') + idSuffix;
    }

    private void editTyping(Document value, String group) {
        if (group != null && group.equals(typing) && groupDepth == 0 && !undo.isEmpty()) {
            // the next keystroke of the same word: no new undo step
            redo.clear();
            redoStates.clear();
            replace(recalculated(value));
        } else {
            setDocument(value);
        }
        typing = group;
    }

    private void replace(final Paragraph p, String group) {
        editTyping(withList(p.id, new SetAt(p)), group);
    }

    private void replace(final Paragraph p, String group, Anchors map) {
        editTyping(Anchors.apply(withList(p.id, new SetAt(p)), map, p.id, 0), group);
    }

    /// Moves comment anchors with an edit, so a comment stays on the words it was made on.
    /// An anchor in a paragraph the edit removed goes to `fallbackId`/`fallbackOffset`.
    abstract static class Anchors {
        /// The new position of an anchor, or null when the edit leaves it where it is.
        abstract TextPosition map(String id, int offset, boolean isStart);

        static Document apply(Document d, Anchors m, String fallbackId, int fallbackOffset) {
            if (d.comments.isEmpty()) {
                return d;
            }
            // one pass over the document, not one per anchor: this runs on every keystroke
            Map<String, Integer> lengths = new HashMap<String, Integer>();
            lengths(d.blocks, lengths);
            List<Comment> out = new ArrayList<Comment>(d.comments.size());
            boolean changed = false;
            for (Comment c : d.comments) {
                // a point comment moves as one point, or typing at it would invert it
                boolean point = c.startId.equals(c.endId) && c.start == c.end;
                TextPosition a = place(lengths, m, c.startId, c.start, !point, fallbackId, fallbackOffset);
                TextPosition b = place(lengths, m, c.endId, c.end, false, fallbackId, fallbackOffset);
                if (a.paragraphId.equals(c.startId) && a.offset == c.start
                        && b.paragraphId.equals(c.endId) && b.offset == c.end) {
                    out.add(c);
                } else {
                    out.add(c.withAnchors(a.paragraphId, a.offset, b.paragraphId, b.offset));
                    changed = true;
                }
            }
            return changed ? d.withComments(out) : d;
        }

        private static TextPosition place(Map<String, Integer> lengths, Anchors m, String id, int offset,
                boolean isStart, String fallbackId, int fallbackOffset) {
            TextPosition t = m.map(id, offset, isStart);
            if (t == null) {
                t = new TextPosition(id, offset);
            }
            Integer length = lengths.get(t.paragraphId);
            if (length == null) {
                return new TextPosition(fallbackId, fallbackOffset);
            }
            return new TextPosition(t.paragraphId, Math.min(t.offset, length.intValue()));
        }

        private static void lengths(List<Block> blocks, Map<String, Integer> out) {
            for (Block b : blocks) {
                if (b instanceof Paragraph) {
                    Paragraph p = (Paragraph) b;
                    out.put(p.id, Integer.valueOf(p.text.length()));
                    for (int i = 0; i < p.text.length(); i++) {
                        Inline o = p.text.objectAt(i);
                        if (o instanceof Note) {
                            lengths(((Note) o).blocks, out);
                        }
                    }
                } else if (b instanceof Table) {
                    Table t = (Table) b;
                    for (int r = 0; r < t.rows(); r++) {
                        for (int c = 0; c < t.columns(); c++) {
                            lengths(t.cell(r, c), out);
                        }
                    }
                }
            }
        }

        /// Characters removed from `pid` where `removed` is set, by index before the edit.
        static Anchors removed(final String pid, final boolean[] removed) {
            return new Anchors() {
                @Override
                TextPosition map(String id, int offset, boolean isStart) {
                    if (!id.equals(pid)) {
                        return null;
                    }
                    int o = offset;
                    for (int k = 0; k < offset && k < removed.length; k++) {
                        if (removed[k]) {
                            o--;
                        }
                    }
                    return o == offset ? null : new TextPosition(id, o);
                }
            };
        }

        /// Text inserted at `at`: what follows moves on; an anchor right at the insertion
        /// stays before it when it ends a comment and after it when it starts one, so typing
        /// at either edge stays outside.
        static Anchors inserted(final String pid, final int at, final int length) {
            return new Anchors() {
                @Override
                TextPosition map(String id, int offset, boolean isStart) {
                    if (id.equals(pid) && (offset > at || offset == at && isStart)) {
                        return new TextPosition(id, offset + length);
                    }
                    return null;
                }
            };
        }

        /// Text deleted from `aId`/`start` to `bId`/`end`, the rest of `bId` joining `aId`.
        static Anchors deleted(final String aId, final int start, final String bId, final int end) {
            return new Anchors() {
                @Override
                TextPosition map(String id, int offset, boolean isStart) {
                    if (id.equals(bId) && (offset >= start || !aId.equals(bId))) {
                        int o = offset <= end ? start : start + offset - end;
                        return new TextPosition(aId, o);
                    }
                    if (id.equals(aId) && offset > start) {
                        return new TextPosition(aId, start);
                    }
                    return null;
                }
            };
        }

        /// `pid` split at `at`, what follows going to `newId`.
        static Anchors split(final String pid, final int at, final String newId) {
            return new Anchors() {
                @Override
                TextPosition map(String id, int offset, boolean isStart) {
                    if (id.equals(pid) && (offset > at || offset == at && isStart)) {
                        return new TextPosition(newId, offset - at);
                    }
                    return null;
                }
            };
        }

        /// `pid` joined to the end of `intoId`, which was `length` long.
        static Anchors joined(final String pid, final String intoId, final int length) {
            return new Anchors() {
                @Override
                TextPosition map(String id, int offset, boolean isStart) {
                    return id.equals(pid) ? new TextPosition(intoId, length + offset) : null;
                }
            };
        }
    }

    private Paragraph paragraph(TextPosition at) {
        Paragraph p = findParagraph(at.paragraphId);
        if (p == null) {
            throw new IllegalArgumentException("No paragraph " + at.paragraphId);
        }
        return p;
    }

    private static int clamp(int offset, Paragraph p) {
        return Math.max(0, Math.min(p.text.length(), offset));
    }

    /// Orders two positions by where they are in the document.
    ///
    /// #### Parameters
    ///
    /// - `a`: one position
    ///
    /// - `b`: the other
    ///
    /// #### Returns
    ///
    /// the two, earlier first
    public TextPosition[] order(TextPosition a, TextPosition b) {
        if (a.paragraphId.equals(b.paragraphId)) {
            return a.offset <= b.offset ? new TextPosition[] {a, b} : new TextPosition[] {b, a};
        }
        List<String> ids = new ArrayList<String>();
        collectIds(document.blocks, ids);
        int ia = ids.indexOf(a.paragraphId);
        int ib = ids.indexOf(b.paragraphId);
        return ia <= ib ? new TextPosition[] {a, b} : new TextPosition[] {b, a};
    }

    /// Every paragraph id in reading order, cells and notes included.
    static void collectIds(List<Block> blocks, List<String> out) {
        for (Block b : blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                out.add(p.id);
                for (int i = 0; i < p.text.length(); i++) {
                    Inline o = p.text.objectAt(i);
                    if (o instanceof Note) {
                        collectIds(((Note) o).blocks, out);
                    }
                }
            } else if (b instanceof Table) {
                Table t = (Table) b;
                for (int r = 0; r < t.rows(); r++) {
                    for (int c = 0; c < t.columns(); c++) {
                        collectIds(t.cell(r, c), out);
                    }
                }
            }
        }
    }
    /// Puts a paragraph in place of the one at the index.
    private static final class SetAt implements ListEdit {
        private final Paragraph p;

        SetAt(Paragraph p) {
            this.p = p;
        }

        @Override
        public List<Block> apply(List<Block> list, int index) {
            list.set(index, p);
            return list;
        }
    }

    /// Deletes from an offset of one paragraph to an offset of a later one in the same list.
    private static final class JoinRange implements ListEdit {
        private final Paragraph a;
        private final int start;
        private final Paragraph b;
        private final int end;

        JoinRange(Paragraph a, int start, Paragraph b, int end) {
            this.a = a;
            this.start = start;
            this.b = b;
            this.end = end;
        }

        @Override
        public List<Block> apply(List<Block> list, int index) {
            int last = -1;
            for (int i = index + 1; i < list.size(); i++) {
                if (list.get(i) instanceof Paragraph && ((Paragraph) list.get(i)).id.equals(b.id)) {
                    last = i;
                    break;
                }
            }
            if (last < 0) {
                // not in the same list: delete to the end of the first paragraph only
                list.set(index, a.withText(a.text.delete(start, a.text.length())));
                return list;
            }
            RichText joined = a.text.substring(0, start).append(b.text.substring(end, b.text.length()));
            list.set(index, a.withText(joined));
            for (int i = last; i > index; i--) {
                list.remove(i);
            }
            return list;
        }
    }

    /// Splits a paragraph at an offset into it and a new paragraph.
    private static final class Split implements ListEdit {
        private final Paragraph p;
        private final int offset;
        private final String id;

        Split(Paragraph p, int offset, String id) {
            this.p = p;
            this.offset = offset;
            this.id = id;
        }

        @Override
        public List<Block> apply(List<Block> list, int index) {
            list.set(index, p.withText(p.text.substring(0, offset)));
            Paragraph tail = p.withId(id).withText(p.text.substring(offset, p.text.length()))
                    .withPageBreak(false).withListStart(0);
            if (p.style.startsWith("Heading") || "Title".equals(p.style)) {
                tail = tail.withStyle("Normal");
            }
            list.add(index + 1, tail);
            return list;
        }
    }

    /// Joins a paragraph to the paragraph before it.
    private static final class JoinPrevious implements ListEdit {
        TextPosition result;

        @Override
        public List<Block> apply(List<Block> list, int index) {
            if (index == 0 || !(list.get(index - 1) instanceof Paragraph)) {
                return list;
            }
            Paragraph prev = (Paragraph) list.get(index - 1);
            Paragraph p = (Paragraph) list.get(index);
            result = new TextPosition(prev.id, prev.text.length());
            list.set(index - 1, prev.withText(prev.text.append(p.text)));
            list.remove(index);
            return list;
        }
    }
}
