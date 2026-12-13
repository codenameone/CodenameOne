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

import com.codename1.art.ArtComment;
import com.codename1.art.ArtListener;
import com.codename1.art.ArtModel;
import com.codename1.presentation.PresentationListener;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideComment;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.ThreadedComment;
import com.codename1.spreadsheet.Workbook;
import com.codename1.spreadsheet.WorkbookListener;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentListener;
import com.codename1.wordprocessing.DocumentModel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Each editor's comments as a [CommentSync.Side]: Docs' ranged comments, Sheets' cell
/// threads, Slides' slide comments and Draw's drawing comments. A comment arriving from a
/// collaborator goes through the editor's model like a local edit, so views and the comments
/// pane follow it.
final class CommentSides {
    private CommentSides() {
    }

    private static String flag(boolean b) {
        return b ? "1" : "0";
    }

    private static int num(String s) {
        try {
            return s == null ? 0 : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static double dbl(String s) {
        try {
            return s == null ? 0 : Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---- Docs ----
    static CommentSync.Side docs(final DocumentModel model) {
        return new CommentSync.Side() {
            private String enc(Comment c) {
                return CommentSync.encode(c.id, c.author, c.date, c.text, flag(c.resolved), c.startId,
                        String.valueOf(c.start), c.endId, String.valueOf(c.end), c.parentId);
            }

            @Override
            public List<String[]> read() {
                List<String[]> out = new ArrayList<String[]>();
                for (Comment c : model.getDocument().comments) {
                    out.add(new String[] {c.id, enc(c)});
                }
                return out;
            }

            @Override
            public void write(List<String> encoded) {
                Map<String, Comment> mine = new HashMap<String, Comment>();
                for (Comment c : model.getDocument().comments) {
                    mine.put(enc(c), c);
                }
                List<Comment> next = new ArrayList<Comment>();
                for (String e : encoded) {
                    Comment same = mine.get(e);
                    if (same != null) {
                        // unchanged: keep it whole, with what the encoding leaves out
                        next.add(same);
                        continue;
                    }
                    List<String> f = CommentSync.decode(e);
                    if (f.size() < 10 || f.get(0) == null || f.get(5) == null || f.get(7) == null) {
                        continue;
                    }
                    next.add(new Comment(f.get(0), f.get(1), f.get(2), f.get(3), "1".equals(f.get(4)), f.get(5),
                            num(f.get(6)), f.get(7), num(f.get(8)), f.get(9)));
                }
                Document d = model.getDocument();
                model.setDocument(d.withComments(next));
            }

            @Override
            public Runnable listen(final Runnable r) {
                final DocumentListener l = (m, before, after) -> {
                    if (!before.comments.equals(after.comments)) {
                        r.run();
                    }
                };
                model.addDocumentListener(l);
                return () -> model.removeDocumentListener(l);
            }
        };
    }

    // ---- Sheets: one entry per commented cell, the whole thread ----
    static CommentSync.Side sheets(final Workbook workbook) {
        return new CommentSync.Side() {
            private Map<String, String> now() {
                Map<String, String> out = new LinkedHashMap<String, String>();
                for (int i = 0; i < workbook.getSheetCount(); i++) {
                    Sheet s = workbook.getSheet(i);
                    for (int[] at : s.getCommentedCells()) {
                        List<ThreadedComment> t = s.getThreadedComments(at[0], at[1]);
                        if (t.isEmpty()) {
                            continue;
                        }
                        List<String> f = new ArrayList<String>();
                        f.add(s.getName());
                        f.add(String.valueOf(at[0]));
                        f.add(String.valueOf(at[1]));
                        for (ThreadedComment c : t) {
                            f.add(c.id);
                            f.add(c.parentId);
                            f.add(c.author);
                            f.add(c.date);
                            f.add(c.text);
                            f.add(flag(c.resolved));
                        }
                        out.put(s.getName() + "!" + at[0] + ":" + at[1], CommentSync.encode(f.toArray(new String[f.size()])));
                    }
                }
                return out;
            }

            @Override
            public List<String[]> read() {
                List<String[]> out = new ArrayList<String[]>();
                for (Map.Entry<String, String> e : now().entrySet()) {
                    out.add(new String[] {e.getKey(), e.getValue()});
                }
                return out;
            }

            @Override
            public void write(List<String> encoded) {
                Map<String, String> have = now();
                Map<String, String> want = new LinkedHashMap<String, String>();
                for (String e : encoded) {
                    List<String> f = CommentSync.decode(e);
                    if (f.size() >= 3) {
                        want.put(f.get(0) + "!" + f.get(1) + ":" + f.get(2), e);
                    }
                }
                for (Map.Entry<String, String> h : have.entrySet()) {
                    if (!want.containsKey(h.getKey())) {
                        List<String> f = CommentSync.decode(h.getValue());
                        Sheet s = workbook.getSheet(f.get(0));
                        if (s != null) {
                            s.setThreadedComments(num(f.get(1)), num(f.get(2)), null);
                        }
                    }
                }
                for (Map.Entry<String, String> w : want.entrySet()) {
                    if (w.getValue().equals(have.get(w.getKey()))) {
                        continue;
                    }
                    List<String> f = CommentSync.decode(w.getValue());
                    Sheet s = workbook.getSheet(f.get(0));
                    if (s == null) {
                        continue;
                    }
                    List<ThreadedComment> t = new ArrayList<ThreadedComment>();
                    for (int i = 3; i + 5 < f.size(); i += 6) {
                        t.add(new ThreadedComment(f.get(i), f.get(i + 1), f.get(i + 2), f.get(i + 3), f.get(i + 4),
                                "1".equals(f.get(i + 5))));
                    }
                    s.setThreadedComments(num(f.get(1)), num(f.get(2)), t);
                }
            }

            @Override
            public Runnable listen(final Runnable r) {
                final WorkbookListener l = new WorkbookListener() {
                    @Override
                    public void cellEdited(Sheet sheet, int row, int column) {
                        r.run();
                    }

                    @Override
                    public void structureChanged(Sheet sheet, boolean rows, int at, int delta) {
                        r.run();
                    }
                };
                workbook.addWorkbookListener(l);
                return () -> workbook.removeWorkbookListener(l);
            }
        };
    }

    // ---- Slides: each comment names the slide it is on ----
    static CommentSync.Side slides(final PresentationModel model) {
        return new CommentSync.Side() {
            @Override
            public List<String[]> read() {
                List<String[]> out = new ArrayList<String[]>();
                for (Slide s : model.getPresentation().getSlides()) {
                    for (SlideComment c : s.getComments()) {
                        out.add(new String[] {c.id, CommentSync.encode(s.id, c.id, c.parentId, c.author, c.date, c.text,
                                c.elementId, String.valueOf(c.x), String.valueOf(c.y), flag(c.resolved))});
                    }
                }
                return out;
            }

            @Override
            public void write(List<String> encoded) {
                Map<String, List<SlideComment>> per = new HashMap<String, List<SlideComment>>();
                for (String e : encoded) {
                    List<String> f = CommentSync.decode(e);
                    if (f.size() < 10 || f.get(0) == null) {
                        continue;
                    }
                    List<SlideComment> l = per.get(f.get(0));
                    if (l == null) {
                        l = new ArrayList<SlideComment>();
                        per.put(f.get(0), l);
                    }
                    l.add(new SlideComment(f.get(1), f.get(2), f.get(3), f.get(4), f.get(5), f.get(6), dbl(f.get(7)),
                            dbl(f.get(8)), "1".equals(f.get(9))));
                }
                List<Slide> slides = new ArrayList<Slide>(model.getPresentation().getSlides());
                model.beginGroup();
                try {
                    for (int i = 0; i < slides.size(); i++) {
                        List<SlideComment> want = per.get(slides.get(i).id);
                        if (want == null) {
                            want = new ArrayList<SlideComment>();
                        }
                        if (!want.equals(slides.get(i).getComments())) {
                            model.setSlide(i, slides.get(i).withComments(want));
                        }
                    }
                } finally {
                    model.endGroup();
                }
            }

            @Override
            public Runnable listen(final Runnable r) {
                final PresentationListener l = (m, before, after) -> r.run();
                model.addPresentationListener(l);
                return () -> model.removePresentationListener(l);
            }
        };
    }

    // ---- Draw ----
    static CommentSync.Side drawing(final ArtModel model) {
        return new CommentSync.Side() {
            @Override
            public List<String[]> read() {
                List<String[]> out = new ArrayList<String[]>();
                for (ArtComment c : model.getDocument().getComments()) {
                    out.add(new String[] {c.id, CommentSync.encode(c.id, c.parentId, c.author, c.date, c.text, c.nodeId,
                            String.valueOf(c.x), String.valueOf(c.y), flag(c.resolved))});
                }
                return out;
            }

            @Override
            public void write(List<String> encoded) {
                final List<ArtComment> next = new ArrayList<ArtComment>();
                for (String e : encoded) {
                    List<String> f = CommentSync.decode(e);
                    if (f.size() < 9 || f.get(0) == null) {
                        continue;
                    }
                    next.add(new ArtComment(f.get(0), f.get(1), f.get(2), f.get(3), f.get(4), f.get(5), dbl(f.get(6)),
                            dbl(f.get(7)), "1".equals(f.get(8))));
                }
                model.edit(() -> model.getDocument().setComments(next));
            }

            @Override
            public Runnable listen(final Runnable r) {
                final ArtListener l = (m, content) -> {
                    if (content) {
                        r.run();
                    }
                };
                model.addArtListener(l);
                return () -> model.removeArtListener(l);
            }
        };
    }
}
