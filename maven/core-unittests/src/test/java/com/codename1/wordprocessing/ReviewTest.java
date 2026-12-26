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

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.Image;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Tracked changes and review comments: recording, accepting, rejecting, and the view.
class ReviewTest extends UITestBase {
    static DocumentModel model(String... texts) {
        List<Block> b = new ArrayList<Block>();
        for (int i = 0; i < texts.length; i++) {
            b.add(DocumentLayoutTest.para("p" + i, texts[i]));
        }
        return new DocumentModel(new Document(b, null, null, 100));
    }

    static String text(DocumentModel m, String id) {
        return m.findParagraph(id).text.plainText();
    }

    @FormTest
    void trackedEditsAreKeptUntilAccepted() {
        DocumentModel m = model("Hello world");
        m.setAuthor("Ada");
        m.setTrackChanges(true);
        assertTrue(m.getDocument().trackChanges);
        m.insertText(new TextPosition("p0", 5), " big", null);
        m.delete(new TextPosition("p0", 0), new TextPosition("p0", 1));
        assertEquals("Hello big world", text(m, "p0"));
        assertTrue(m.findParagraph("p0").text.styleAt(0).revision.isDeletion());
        assertEquals("Ada", m.findParagraph("p0").text.styleAt(6).revision.author);
        assertEquals(2, m.getRevisions().size());
        // deleting text inserted under tracking removes it outright
        m.delete(new TextPosition("p0", 8), new TextPosition("p0", 9));
        assertEquals("Hello bi world", text(m, "p0"));
        assertEquals(4, m.acceptRevisions(null));
        assertEquals("ello bi world", text(m, "p0"));
        assertTrue(m.getRevisions().isEmpty());
        m.undo();
        assertEquals("Hello bi world", text(m, "p0"));
        assertEquals(4, m.rejectRevisions(null));
        assertEquals("Hello world", text(m, "p0"));
        assertNull(m.findParagraph("p0").text.styleAt(0).revision);
    }

    @FormTest
    void acceptOneRevisionAndTrackAcrossParagraphs() {
        DocumentModel m = model("abc", "def");
        m.setTrackChanges(true);
        m.insertText(new TextPosition("p1", 3), "!", null);
        m.delete(new TextPosition("p0", 2), new TextPosition("p1", 1));
        assertEquals("abc", text(m, "p0"));
        assertEquals("def!", text(m, "p1"));
        List<Revision> revs = m.getRevisions();
        assertEquals(2, revs.size());
        Revision del = revs.get(0).isDeletion() ? revs.get(0) : revs.get(1);
        assertEquals(2, m.acceptRevisions(del.id));
        // the deletion took the paragraph break with it, so accepting it joins the two
        assertEquals("abef!", text(m, "p0"));
        assertNull(m.findParagraph("p1"));
        assertEquals(1, m.getRevisions().size());
    }

    @FormTest
    void trackedChangesSurviveDocx() throws Exception {
        DocumentModel m = model("Hello");
        m.setAuthor("Ada");
        m.setTrackChanges(true);
        m.insertText(new TextPosition("p0", 5), "!", null);
        m.delete(new TextPosition("p0", 0), new TextPosition("p0", 1));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.getDocument().write(out, Document.Format.DOCX);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.DOCX);
        RichText t = ((Paragraph) back.get(0)).text;
        assertEquals("Hello!", t.plainText());
        assertTrue(t.styleAt(0).revision.isDeletion());
        assertFalse(t.styleAt(5).revision.isDeletion());
        assertEquals("Ada", t.styleAt(5).revision.author);
    }

    @FormTest
    void newCommentsAreDatedAndKeepTheDateThroughDocxAndOdt() throws Exception {
        DocumentModel m = model("Hello world");
        m.setAuthor("Ada");
        Comment c = m.addComment(new TextPosition("p0", 0), new TextPosition("p0", 5), "why?");
        Comment r = m.replyToComment(c.id, "because");
        // an undated comment shows no time in the comments pane, nor in Word or Writer
        assertTrue(c.date.length() == 20 && c.date.charAt(10) == 'T' && c.date.endsWith("Z"), c.date);
        assertTrue(r.date.length() == 20 && r.date.charAt(10) == 'T', r.date);
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT};
        for (int i = 0; i < formats.length; i++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            m.getDocument().write(out, formats[i]);
            Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), formats[i]);
            assertEquals(2, back.comments.size(), formats[i].toString());
            for (Comment x : back.comments) {
                assertTrue(x.date.startsWith(c.date.substring(0, 16)), formats[i] + ": " + x.date);
            }
        }
    }

    @FormTest
    void commentsAddResolveRemove() {
        DocumentModel m = model("one two", "three");
        m.setAuthor("Bo");
        Comment c = m.addComment(new TextPosition("p1", 2), new TextPosition("p0", 4), "why?");
        assertEquals("p0", c.startId);
        assertEquals(4, c.start);
        assertEquals("Bo", c.author);
        assertEquals(1, m.commentsAt(new TextPosition("p0", 5)).size());
        assertEquals(1, m.commentsAt(new TextPosition("p1", 0)).size());
        assertTrue(m.commentsAt(new TextPosition("p0", 1)).isEmpty());
        assertTrue(m.commentsAt(new TextPosition("p1", 4)).isEmpty());
        assertTrue(m.setCommentResolved(c.id, true));
        assertTrue(m.getDocument().comments.get(0).resolved);
        assertTrue(m.removeComment(c.id));
        assertTrue(m.getDocument().comments.isEmpty());
        m.undo();
        assertEquals(1, m.getDocument().comments.size());
        assertFalse(m.removeComment("nope"));
    }

    @FormTest
    void viewPaintsReviewAndCommentsSelection() {
        DocumentModel m = model("Hello world");
        DocumentView v = new DocumentView(m);
        Form f = new Form();
        f.add(v);
        f.show();
        flushSerialCalls();
        v.setSelection(new TextPosition("p0", 0), new TextPosition("p0", 5));
        Comment c = v.commentSelection("note");
        assertNotNull(c);
        v.setCaret(new TextPosition("p0", 2));
        assertEquals(Arrays.asList(c), v.getCommentsAtCaret());
        m.setTrackChanges(true);
        v.setCaret(new TextPosition("p0", 0));
        v.deleteForward();
        assertEquals(new TextPosition("p0", 1), v.getCaret());
        assertEquals("Hello world", text(m, "p0"));
        v.setWidth(400);
        v.setHeight(300);
        Image img = Image.createImage(400, 300);
        v.paintComponent(img.getGraphics());
    }

    @FormTest
    void commentsFollowEdits() {
        DocumentModel m = model("one two three", "four");
        Comment c = m.addComment(new TextPosition("p0", 4), new TextPosition("p0", 7), "x");
        m.insertText(new TextPosition("p0", 0), "zero ", null);
        Comment d = m.getDocument().comments.get(0);
        assertEquals("two", text(m, "p0").substring(d.start, d.end));
        // typing right at either edge stays outside the comment
        m.insertText(new TextPosition("p0", d.end), "s", null);
        d = m.getDocument().comments.get(0);
        assertEquals("two", text(m, "p0").substring(d.start, d.end));
        TextPosition n = m.splitParagraph(new TextPosition("p0", 5));
        d = m.getDocument().comments.get(0);
        assertEquals(n.paragraphId, d.startId);
        assertEquals("two", text(m, n.paragraphId).substring(d.start, d.end));
        m.joinWithPrevious(n.paragraphId);
        d = m.getDocument().comments.get(0);
        assertEquals("p0", d.endId);
        assertEquals("two", text(m, "p0").substring(d.start, d.end));
        m.delete(new TextPosition("p0", 0), new TextPosition("p1", 2));
        d = m.getDocument().comments.get(0);
        assertEquals(c.id, d.id);
        assertEquals("p0", d.startId);
        assertTrue(d.start <= d.end && d.end <= text(m, "p0").length());
    }

    @FormTest
    void eachTypingRunIsItsOwnRevisionAndOthersInsertionsSurviveADelete() {
        DocumentModel m = model("");
        m.setAuthor("Ann");
        m.setTrackChanges(true);
        TextPosition at = m.insertText(new TextPosition("p0", 0), "a", null);
        at = m.insertText(at, "b", null);
        at = m.insertText(at, " ", null);
        // the word ended: the next one is a revision of its own
        m.insertText(at, "c", null);
        assertEquals(2, m.getRevisions().size());
        m.setAuthor("Bob");
        m.delete(new TextPosition("p0", 0), new TextPosition("p0", 1));
        assertEquals("ab c", text(m, "p0"));
        assertTrue(m.findParagraph("p0").text.styleAt(0).revision.isDeletion());
    }

    @FormTest
    void backspaceRemovesAWholeSurrogatePair() {
        DocumentModel m = model("a\ud83d\ude00");
        DocumentView v = new DocumentView(m);
        v.setCaret(new TextPosition("p0", 3));
        v.deleteBackward();
        assertEquals("a", text(m, "p0"));
        m.reset(new Document(new ArrayList<Block>(Arrays.asList((Block) DocumentLayoutTest.para("q", "\ud83d\ude00b"))), null, null, 100));
        v.setCaret(new TextPosition("q", 0));
        v.deleteForward();
        assertEquals("b", text(m, "q"));
    }

    @FormTest
    void commentsSurviveDeletesAfterThemPointsAndRejectedRevisions() {
        DocumentModel m = model("one two three four");
        m.addComment(new TextPosition("p0", 4), new TextPosition("p0", 7), "x");
        m.delete(new TextPosition("p0", 10), new TextPosition("p0", 12));
        Comment d = m.getDocument().comments.get(0);
        assertEquals("two", text(m, "p0").substring(d.start, d.end));
        Comment point = m.addComment(new TextPosition("p0", 1), new TextPosition("p0", 1), "here");
        m.insertText(new TextPosition("p0", 1), "zz", null);
        for (Comment c : m.getDocument().comments) {
            if (c.id.equals(point.id)) {
                assertEquals(c.start, c.end);
            }
        }
        DocumentModel r = model("one two");
        r.setTrackChanges(true);
        r.insertText(new TextPosition("p0", 0), "zero ", null);
        r.setTrackChanges(false);
        r.addComment(new TextPosition("p0", 9), new TextPosition("p0", 12), "y");
        r.rejectRevisions(null);
        d = r.getDocument().comments.get(0);
        assertEquals("two", text(r, "p0").substring(d.start, d.end));
    }
}
