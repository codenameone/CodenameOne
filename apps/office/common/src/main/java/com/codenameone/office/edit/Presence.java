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

import com.codename1.ui.Component;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Painter;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.painter.PainterChain;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Where people are in a shared part: this person's caret, sent to the others, and
/// the others' carets, drawn over the editor. Positions are anchored to the shared
/// objects' element ids, never to indexes, so a caret stays on its character while
/// someone else types before it.
public abstract class Presence {
    /// Someone else's position.
    public static final class Remote {
        private final String user;
        private final int color;
        private final Map<String, Object> frame;

        /// A position.
        ///
        /// #### Parameters
        ///
        /// - `user`: who
        /// - `color`: their color
        /// - `frame`: their last presence frame
        public Remote(String user, int color, Map<String, Object> frame) {
            this.user = user;
            this.color = color;
            this.frame = new java.util.HashMap<String, Object>(frame);
        }

        /// Who.
        ///
        /// #### Returns
        ///
        /// the account
        public String getUser() {
            return user;
        }

        /// Their color.
        ///
        /// #### Returns
        ///
        /// RGB
        public int getColor() {
            return color;
        }

        /// A field of their frame as text.
        ///
        /// #### Parameters
        ///
        /// - `key`: the field
        ///
        /// #### Returns
        ///
        /// the value, or null
        public String get(String key) {
            Object v = frame.get(key);
            return v instanceof String ? (String) v : null;
        }
    }

    /// What `rect` answers for a position that is not visible.
    protected static final int[] NOWHERE = new int[0];

    private final List<Remote> others = new ArrayList<Remote>();
    private Runnable changed;

    /// This person's position as JSON members, `"part":"..","anchor":".."`, or an
    /// empty string when there is none.
    ///
    /// #### Returns
    ///
    /// the members
    public abstract String local();

    /// The rectangle, in screen coordinates, where someone's caret is.
    ///
    /// #### Parameters
    ///
    /// - `remote`: the position
    ///
    /// #### Returns
    ///
    /// `{x, y, width, height}`, or `NOWHERE` when it is not visible
    protected abstract int[] rect(Remote remote);

    /// The component the carets are drawn over.
    ///
    /// #### Returns
    ///
    /// the editor
    protected abstract Component surface();

    /// Calls `r` whenever this person's position changes.
    ///
    /// #### Parameters
    ///
    /// - `r`: the callback
    public void setOnLocalChange(Runnable r) {
        changed = r;
    }

    /// Subclasses call this when the local caret moved.
    protected final void localChanged() {
        if (changed != null) {
            changed.run();
        }
    }

    /// Shows the others' positions.
    ///
    /// #### Parameters
    ///
    /// - `remotes`: everyone else's latest position
    public void show(List<Remote> remotes) {
        others.clear();
        others.addAll(remotes);
        Form f = surface().getComponentForm();
        if (f == null) {
            return;
        }
        if (carets == null) {
            // a chain, since inverted editing paints the same glass pane
            carets = new Carets();
            PainterChain.installGlassPane(f, carets);
        }
        f.repaint();
    }

    private Carets carets;

    private final class Carets implements Painter {
        @Override
        public void paint(Graphics g, Rectangle clip) {
            Component s = surface();
            int sx = s.getAbsoluteX();
            int sy = s.getAbsoluteY();
            int fx = s.getComponentForm() == null ? 0 : s.getComponentForm().getAbsoluteX();
            int fy = s.getComponentForm() == null ? 0 : s.getComponentForm().getAbsoluteY();
            for (Remote r : others) {
                int[] at = rect(r);
                if (at.length < 4 || at[0] < sx || at[1] < sy || at[0] > sx + s.getWidth()
                        || at[1] > sy + s.getHeight()) {
                    continue;
                }
                int x = at[0] - fx;
                int y = at[1] - fy;
                g.setColor(r.getColor());
                g.setAlpha(255);
                if (at[2] > 2) {
                    // a cell: an outline around it
                    g.drawRect(x, y, at[2] - 1, at[3] - 1);
                    g.drawRect(x + 1, y + 1, at[2] - 3, at[3] - 3);
                } else {
                    g.fillRect(x, y, 2, at[3]);
                }
                String name = r.getUser();
                int at2 = name.indexOf('@');
                if (at2 > 0) {
                    name = name.substring(0, at2);
                }
                int w = g.getFont().stringWidth(name) + 6;
                int h = g.getFont().getHeight();
                g.fillRect(x, y - h, w, h);
                g.setColor(0xffffff);
                g.drawString(name, x + 3, y - h);
            }
        }
    }
}
