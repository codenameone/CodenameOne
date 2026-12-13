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
package com.codenameone.office.ui;

import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Painter;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.painter.PainterChain;
import java.util.ArrayList;
import java.util.List;

/// The comment markers every editor draws on its canvas: a small note at the top right corner
/// of each open thread's anchor, as Pages and Keynote mark a comment. One painter serves Docs,
/// Sheets, Slides and Draw; where a marker goes is the store's (`CommentStore.marker`).
/// A spreadsheet cell gets a small corner flag inside its own bounds instead (Numbers does the
/// same), so a marker never covers the cell's value. A click on a marker opens its thread in the comments pane. Resolved threads draw no marker.
public final class CommentMarkers implements Painter {
    private static final String KEY = "office.commentMarkers";
    private static final int FILL = 0xf5c400;
    private static final int EDGE = 0xa88600;
    private static final int ACTIVE = 0xff8a00;

    private final Form form;
    private final CommentStore store;
    // the markers last painted, as id, x, y, so a click hits what is on screen
    private final List<Object[]> shown = new ArrayList<Object[]>();

    private CommentMarkers(Form form, CommentStore store) {
        this.form = form;
        this.store = store;
    }

    /// Draws `store`'s markers over `form` and opens a thread on a click; once per form.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form, or null to do nothing
    /// - `store`: the comments
    public static void attach(Form form, CommentStore store) {
        if (form == null || form.getClientProperty(KEY) != null) {
            return;
        }
        final CommentMarkers m = new CommentMarkers(form, store);
        form.putClientProperty(KEY, m);
        // a chain: presence carets and inverted editing paint the same glass pane
        PainterChain.installGlassPane(form, m);
        form.addPointerPressedListener(m::pressed);
        store.addChangeListener(form::repaint);
    }

    /// The marker size in pixels: a 4 mm square, as large as a fingertip needs.
    ///
    /// #### Returns
    ///
    /// the side
    static int size() {
        return Math.max(12, Display.getInstance().convertToPixels(4));
    }

    /// The thread whose marker is at an absolute point, or null.
    ///
    /// #### Parameters
    ///
    /// - `x`: absolute x
    /// - `y`: absolute y
    ///
    /// #### Returns
    ///
    /// the thread's id, or null
    public String hit(int x, int y) {
        for (int i = shown.size() - 1; i >= 0; i--) {
            Object[] m = shown.get(i);
            int z = ((Integer) m[3]).intValue();
            int mx = ((Integer) m[1]).intValue();
            int my = ((Integer) m[2]).intValue();
            if (x >= mx && x < mx + z && y >= my && y < my + z) {
                return (String) m[0];
            }
        }
        return null;
    }

    /// The painter attached to a form, or null.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// the markers, or null
    public static CommentMarkers of(Form form) {
        Object o = form == null ? null : form.getClientProperty(KEY);
        return o instanceof CommentMarkers ? (CommentMarkers) o : null;
    }

    private void pressed(ActionEvent e) {
        String id = hit(e.getX(), e.getY());
        if (id == null) {
            return;
        }
        e.consume();
        store.reveal(id);
        CommentsPane p = CommentsPane.current(form);
        if (p == null) {
            p = CommentsPane.show(form, store);
        }
        p.startReply(id);
    }

    /// The ids of the threads with a marker on screen, as last painted.
    ///
    /// #### Returns
    ///
    /// the ids, front last
    public List<String> shownIds() {
        List<String> out = new ArrayList<String>();
        for (Object[] m : shown) {
            out.add((String) m[0]);
        }
        return out;
    }

    /// The box a thread's marker occupies, as last laid out.
    ///
    /// #### Parameters
    ///
    /// - `id`: the thread
    ///
    /// #### Returns
    ///
    /// `{x, y, side}` in absolute pixels, or an empty array when it has no marker
    public int[] box(String id) {
        for (Object[] m : shown) {
            if (m[0].equals(id)) {
                return new int[] {((Integer) m[1]).intValue(), ((Integer) m[2]).intValue(),
                    ((Integer) m[3]).intValue()};
            }
        }
        return new int[0];
    }

    /// Works out where every open thread's marker goes, as `paint` does, without drawing.
    public void layout() {
        shown.clear();
        for (CommentStore.Thread t : store.threads()) {
            if (t.resolved) {
                continue;
            }
            int[] at = store.marker(t.id);
            if (at == null || at.length < 2) {
                continue;
            }
            // the note's corner sits on the anchor's corner, inside the canvas edge
            int flag = store.cornerFlag(t.id);
            int z = flag > 0 ? flag : size();
            shown.add(new Object[] {t.id, Integer.valueOf(at[0] - z), Integer.valueOf(at[1]),
                    Integer.valueOf(z), Boolean.valueOf(flag > 0)});
        }
    }

    @Override
    public void paint(Graphics g, Rectangle clip) {
        layout();
        if (shown.isEmpty()) {
            return;
        }
        int fx = form.getAbsoluteX();
        int fy = form.getAbsoluteY();
        String current = store.current();
        int alpha = g.getAlpha();
        g.setAntiAliased(true);
        for (Object[] m : shown) {
            int x = ((Integer) m[1]).intValue() - fx;
            int y = ((Integer) m[2]).intValue() - fy;
            boolean on = m[0].equals(current);
            int z = ((Integer) m[3]).intValue();
            g.setAlpha(255);
            g.setColor(on ? ACTIVE : FILL);
            if (((Boolean) m[4]).booleanValue()) {
                // a corner flag inside the cell: a right triangle on its top right corner
                int[] fxs = {x, x + z, x + z};
                int[] fys = {y, y, y + z};
                g.fillPolygon(fxs, fys, 3);
                g.setColor(EDGE);
                g.drawLine(x, y, x + z, y + z);
                continue;
            }
            // a note with its lower left corner folded, the speech-bubble tail of Pages
            int fold = z / 3;
            g.fillPolygon(new int[] {x, x + z, x + z, x + fold, x},
                    new int[] {y, y, y + z, y + z, y + z - fold}, 5);
            g.setColor(EDGE);
            g.drawPolygon(new int[] {x, x + z, x + z, x + fold, x},
                    new int[] {y, y, y + z, y + z, y + z - fold}, 5);
            g.drawLine(x + z / 4, y + z / 3, x + z * 3 / 4, y + z / 3);
            g.drawLine(x + z / 4, y + z / 2, x + z * 3 / 4, y + z / 2);
        }
        g.setAlpha(alpha);
    }
}
