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

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.PageSpec;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;

/// The View tab's arrangements of the page: pages stacked, side by side or in rows,
/// formatting marks, the ruler, a split window, focus and the immersive reader.
final class DocViewModes {
    private static final String VIEW = "View";
    private final DocumentView view;
    private final Component chrome;
    // what the view is wrapped in once the ruler or the split is shown; null until then
    private Container holder;
    private Ruler ruler;
    private DocumentView second;
    private boolean focus;
    private boolean immersive;
    private float readerZoom = 1;

    /// Modes for a view.
    ///
    /// #### Parameters
    ///
    /// - `view`: the document view
    /// - `chrome`: the toolbar focus hides, or null
    DocViewModes(DocumentView view, Component chrome) {
        this.view = view;
        this.chrome = chrome;
    }

    void register(CommandSet set) {
        set.add(new OfficeCommand("view.newWindow", VIEW, "Window", "New window", FontImage.MATERIAL_OPEN_IN_NEW,
                a -> newWindow()));
        set.add(new OfficeCommand("view.vertical", VIEW, "Page movement", "Vertical", FontImage.MATERIAL_SWAP_VERT,
                a -> across(1)).on(() -> !view.isReflow() && view.getPagesAcross() == 1));
        set.add(new OfficeCommand("view.sideToSide", VIEW, "Page movement", "Side to side",
                FontImage.MATERIAL_SWAP_HORIZ, a -> across(0))
                .on(() -> !view.isReflow() && view.getPagesAcross() <= 0).keywords("horizontal pages book"));
        set.add(new OfficeCommand("view.multiplePages", VIEW, "Zoom", "Multiple pages",
                FontImage.MATERIAL_AUTO_STORIES, a -> across(2))
                .on(() -> !view.isReflow() && view.getPagesAcross() > 1)
                .keywords("two pages spread").arg("pages per row", v -> {
                    int n = (int) Ask.number(v, -1);
                    if (n < 1 || n > 12) {
                        return "Give a number of pages from 1 to 12";
                    }
                    across(n);
                    return null;
                }));
        set.add(new OfficeCommand("view.marks", VIEW, "Show", "Formatting marks",
                FontImage.MATERIAL_FORMAT_TEXTDIRECTION_L_TO_R, a -> view.setShowMarks(!view.isShowMarks()))
                .on(view::isShowMarks).keywords("pilcrow paragraph marks spaces tabs hidden show"));
        set.add(new OfficeCommand("view.ruler", VIEW, "Show", "Ruler", FontImage.MATERIAL_STRAIGHTEN,
                a -> showRuler(ruler == null)).on(() -> ruler != null).keywords("margins inches"));
        set.add(new OfficeCommand("view.split", VIEW, "Window", "Split", FontImage.MATERIAL_HORIZONTAL_SPLIT,
                a -> split(second == null)).on(() -> second != null).keywords("two panes same document"));
        set.add(new OfficeCommand("view.focus", VIEW, "Immersive", "Focus", FontImage.MATERIAL_CENTER_FOCUS_STRONG,
                a -> focus(!focus)).on(() -> focus).keywords("distraction free hide toolbar"));
        set.add(new OfficeCommand("view.immersive", VIEW, "Immersive", "Immersive reader",
                FontImage.MATERIAL_CHROME_READER_MODE, a -> immersive(!immersive)).on(() -> immersive)
                .keywords("large text reading"));
    }

    /// The second pane while the window is split.
    DocumentView getSecondPane() {
        return second;
    }

    private void across(int n) {
        view.setReflow(false);
        view.setPagesAcross(n);
        if (n != 1) {
            // a page width zoom would make one page fill the row
            view.setFitWidth(false);
        }
        view.repaint();
        if (second != null) {
            second.setPagesAcross(n);
        }
    }

    // wraps the view, once, in a container its ruler and second pane can join
    private Container holder() {
        if (holder == null) {
            holder = new Container(new BorderLayout());
            Container parent = view.getParent();
            if (parent != null) {
                parent.replace(view, holder, null);
            }
            holder.add(BorderLayout.CENTER, view);
        }
        return holder;
    }

    private void relayout() {
        if (holder != null && holder.getComponentForm() != null) {
            holder.getComponentForm().revalidate();
        } else if (chrome != null && chrome.getComponentForm() != null) {
            chrome.getComponentForm().revalidate();
        }
    }

    private void showRuler(boolean on) {
        if (on) {
            ruler = new Ruler(view);
            holder().add(BorderLayout.NORTH, ruler);
        } else if (ruler != null) {
            ruler.remove();
            ruler = null;
        }
        relayout();
    }

    /// A second editor form over the same model: an edit in either window shows in both, and
    /// Back returns to the form that opened it.
    com.codename1.ui.Form newWindow() {
        final com.codename1.ui.Form from = CN.getCurrentForm();
        String title = from == null || from.getTitle() == null || from.getTitle().length() == 0 ? "Document"
                : from.getTitle();
        com.codename1.ui.Form f = new com.codename1.ui.Form(title + ":2", new BorderLayout());
        DocumentView other = new DocumentView(view.getModel());
        other.setReflow(view.isReflow());
        other.setZoom(view.getZoom());
        other.setFitWidth(view.isFitWidth());
        other.setEditable(view.isEditable());
        f.add(BorderLayout.CENTER, other);
        if (from != null) {
            f.setBackCommand(com.codename1.ui.Command.create("Back", null, ev -> from.showBack()));
        }
        f.show();
        return f;
    }

    // two panes over the same document, each scrolling on its own; an edit in either shows
    // in both, since both views listen to the one model
    private void split(boolean on) {
        Container h = holder();
        if (on) {
            second = new DocumentView(view.getModel());
            second.setReflow(view.isReflow());
            second.setZoom(view.getZoom());
            second.setFitWidth(view.isFitWidth());
            second.setPagesAcross(view.getPagesAcross());
            second.setEditable(view.isEditable());
            view.remove();
            Container panes = new Container(new GridLayout(2, 1));
            panes.add(view).add(second);
            h.add(BorderLayout.CENTER, panes);
        } else if (second != null) {
            Container panes = view.getParent();
            view.remove();
            if (panes != null) {
                panes.remove();
            }
            second = null;
            h.add(BorderLayout.CENTER, view);
        }
        relayout();
    }

    // the way back out while the toolbar is hidden: a button at the top right and Escape.
    // Without them the immersive reader and focus could only be left from a menu nobody
    // thought to look in
    private Container exitPill;
    private com.codename1.ui.events.ActionListener escape;
    private com.codename1.ui.Form exitForm;

    private void exitControls(boolean on) {
        if (exitForm != null) {
            if (exitPill != null) {
                exitPill.remove();
            }
            exitForm.removeKeyListener(27, escape);
            exitForm.revalidate();
            exitForm = null;
        }
        if (!on || view.getComponentForm() == null) {
            return;
        }
        final String what = immersive ? "Immersive reader" : "Focus";
        final String lower = immersive ? "immersive reader" : "focus";
        com.codename1.ui.Form f = view.getComponentForm();
        com.codename1.ui.Button exit = new com.codename1.ui.Button("Exit " + lower, "RaisedButton");
        FontImage.setMaterialIcon(exit, FontImage.MATERIAL_CLOSE_FULLSCREEN);
        exit.setName("view.exitImmersive");
        exit.setTooltip("Leave " + lower + " (Esc)");
        exit.addActionListener(e -> leave());
        // on a surface of its own, the tooltip's: a bare label over a dark page let the page
        // show through uninverted, a white strip with grey text
        com.codename1.ui.Label hintText = new com.codename1.ui.Label(
                what + ": press Esc or this button to return to editing", "Tooltip");
        Container hint = new Container(new BorderLayout(), "TooltipDialog");
        hint.add(BorderLayout.CENTER, hintText);
        exitPill = new Container(new BorderLayout());
        exitPill.add(BorderLayout.NORTH, FlowLayoutRight.of(exit, hint));
        Container layer = f.getLayeredPane(DocViewModes.class, true);
        layer.setLayout(new BorderLayout());
        layer.add(BorderLayout.NORTH, exitPill);
        escape = e -> leave();
        f.addKeyListener(27, escape);
        exitForm = f;
        f.revalidate();
        // the sentence is for the first moments only; the button stays
        final Container fading = hint;
        com.codename1.ui.util.UITimer.timer(5000, false, f, () -> {
            fading.remove();
            if (exitPill != null && exitPill.getComponentForm() != null) {
                exitPill.getComponentForm().revalidate();
            }
        });
    }

    private void leave() {
        if (immersive) {
            immersive(false);
        } else if (focus) {
            focus(false);
        }
    }

    private void focus(boolean on) {
        focus = on;
        exitControls(on);
        if (chrome != null) {
            chrome.setHidden(on);
            chrome.setVisible(!on);
        }
        if (ruler != null) {
            ruler.setHidden(on);
        }
        relayout();
    }

    // the text reflowed in large type, read only and without the toolbar, until it is
    // turned off again
    private void immersive(boolean on) {
        if (on == immersive) {
            return;
        }
        immersive = on;
        if (on) {
            readerZoom = view.getZoom();
            view.setReflow(true);
            view.setEditable(false);
            view.setZoom(Math.max(1.5f, readerZoom));
        } else {
            view.setZoom(readerZoom);
            view.setReflow(false);
            view.setEditable(true);
        }
        focus(on);
    }

    boolean isFocus() {
        return focus;
    }

    Component getRuler() {
        return ruler;
    }

    /// A ruler over the page in inches, shading the margins.
    // the points between two ticks of the ruler in a unit
    static float tickPoints(String unit) {
        if ("cm".equals(unit)) {
            return 72f / 25.4f;
        }
        return "pt".equals(unit) ? 6 : 9;
    }

    // the ticks between two numbers of the ruler in a unit
    static int ticksPerLabel(String unit) {
        return "cm".equals(unit) || "pt".equals(unit) ? ("pt".equals(unit) ? 12 : 10) : 8;
    }

    static final class Ruler extends Component {
        private final DocumentView view;

        Ruler(DocumentView view) {
            this.view = view;
            setUIID("Container");
            view.addScrollListener((x, y, ox, oy) -> repaint());
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.convertToPixels(40), CN.convertToPixels(4));
        }

        @Override
        public void paint(Graphics g) {
            PageSpec p = view.getModel().getDocument().page;
            float scale = view.getScale();
            int pw = Math.round(p.width * scale);
            int gap = Math.max(4, CN.convertToPixels(3f));
            int left = getX() + (view.isReflow() ? 0 : Math.max(gap, (view.getWidth() - pw) / 2))
                    - view.getScrollX();
            int h = getHeight();
            g.setColor(0xd0d4da);
            g.fillRect(getX(), getY(), getWidth(), h);
            g.setColor(0xffffff);
            int ml = Math.round(p.left * scale);
            int mr = Math.round(p.right * scale);
            g.fillRect(left + ml, getY() + 1, Math.max(0, pw - ml - mr), h - 2);
            g.setColor(0x5a6270);
            // ticks from the left margin in the unit Settings names: eighths of an inch, a
            // number at each inch; millimetres, a number at each centimetre; or 6 points, a
            // number every 72
            String unit = com.codenameone.office.ui.OfficePreferences.units();
            float minor = tickPoints(unit);
            int major = ticksPerLabel(unit);
            float step = minor * scale;
            int count = (int) (p.width / minor);
            for (int i = -(int) (p.left / minor); i <= count; i++) {
                int x = left + ml + Math.round(i * step);
                int t = i % major == 0 ? h / 2 : i % (major / 2) == 0 ? h / 3 : h / 6;
                g.drawLine(x, getY() + h - t, x, getY() + h - 1);
                if (i % major == 0 && i > 0) {
                    int n = "pt".equals(unit) ? Math.round(i * minor) : i / major;
                    g.drawString(Integer.toString(n), x + 2, getY());
                }
            }
        }
    }

    // a row at the right edge: the hint, then the button
    static final class FlowLayoutRight {
        private FlowLayoutRight() {
        }

        static Container of(Component button, Component hint) {
            Container row = new Container(new com.codename1.ui.layouts.FlowLayout(Component.RIGHT));
            row.add(hint).add(button);
            return row;
        }
    }
}
