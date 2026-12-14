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

import com.codename1.art.ArtView;
import com.codename1.presentation.SlideView;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.DocumentView;

/// The zoom every editor shares: one set of steps, one menu of percentages, Actual Size and
/// Zoom to Fit, whether the content is a page, a sheet, a slide or a drawing. Pages, Numbers
/// and Keynote scale only the content; the toolbar, inspector, sidebar and this control keep
/// their size. Chrome that belongs to the content (a spreadsheet's headers and sheet tabs)
/// scales with it.
public final class ZoomControl {
    // the percentages the menu offers, as Pages lists them
    private static final int[] PERCENTS = {50, 75, 100, 125, 150, 200};
    /// The percentages the menu offers, as Pages lists them.
    ///
    /// #### Returns
    ///
    /// a copy of them
    public static int[] percents() {
        int[] out = new int[PERCENTS.length];
        System.arraycopy(PERCENTS, 0, out, 0, out.length);
        return out;
    }

    /// The label of the fit entry.
    public static final String FIT = "Fit";
    // one step of zoom in or out, the same in every editor
    private static final float STEP = 1.25f;
    private static final float MIN = 0.25f;
    private static final float MAX = 4f;

    private final Component view;

    /// A control over one view.
    ///
    /// #### Parameters
    ///
    /// - `view`: a `DocumentView`, `DataGrid`, `SlideView` or `ArtView`
    public ZoomControl(Component view) {
        this.view = view;
    }

    /// The zoom control of an editor: the first zoomable view inside it, depth first.
    ///
    /// #### Parameters
    ///
    /// - `root`: the editor's component
    ///
    /// #### Returns
    ///
    /// the control, or null when nothing in it zooms
    public static ZoomControl find(Component root) {
        Component v = zoomable(root);
        return v == null ? null : new ZoomControl(v);
    }

    private static Component zoomable(Component c) {
        if (c instanceof DocumentView || c instanceof DataGrid || c instanceof SlideView
                || c instanceof ArtView) {
            return c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component found = zoomable(k.getComponentAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /// The view this control zooms.
    public Component getView() {
        return view;
    }

    /// The zoom, 1 for actual size (a slide's whole-slide fit, which is the size Keynote edits at).
    public float getZoom() {
        if (view instanceof DocumentView) {
            return ((DocumentView) view).getZoom();
        }
        if (view instanceof DataGrid) {
            return ((DataGrid) view).getZoom();
        }
        if (view instanceof SlideView) {
            return ((SlideView) view).getZoom();
        }
        return (float) ((ArtView) view).getZoom();
    }

    /// Sets the zoom, kept between a quarter and four times.
    ///
    /// #### Parameters
    ///
    /// - `z`: the zoom, 1 for actual size
    public void setZoom(float z) {
        float v = Math.max(MIN, Math.min(MAX, z));
        if (view instanceof DocumentView) {
            DocumentView d = (DocumentView) view;
            d.setFitWidth(false);
            d.setZoom(v);
        } else if (view instanceof DataGrid) {
            ((DataGrid) view).setZoom(v);
        } else if (view instanceof SlideView) {
            ((SlideView) view).setZoom(v);
        } else {
            ((ArtView) view).setZoom(v);
        }
        view.repaint();
        refresh();
    }

    /// Actual size, Cmd+0.
    public void actualSize() {
        setZoom(1f);
    }

    /// One step larger.
    public void zoomIn() {
        setZoom(round(getZoom() * STEP));
    }

    /// One step smaller.
    public void zoomOut() {
        setZoom(round(getZoom() / STEP));
    }

    /// Fits the content to the window: a page's width, a drawing's extent, the whole slide.
    /// A sheet has no single extent to fit, so it returns to actual size, as Numbers does.
    public void fit() {
        if (view instanceof DocumentView) {
            ((DocumentView) view).setFitWidth(true);
        } else if (view instanceof ArtView) {
            ((ArtView) view).fit();
        } else {
            setZoom(1f);
        }
        view.repaint();
        refresh();
    }

    // the zoom button of the window shows the new zoom
    private void refresh() {
        refresh(view);
    }

    /// Updates the window's zoom button after a view was zoomed some other way, such as an
    /// editor's own Zoom In command.
    ///
    /// #### Parameters
    ///
    /// - `view`: the view that zoomed
    public static void refresh(Component view) {
        com.codename1.ui.Form f = view.getComponentForm();
        Component b = f == null ? null : named(f, "zoomControl");
        if (b instanceof Button) {
            ((Button) b).setText(new ZoomControl(view).label());
            if (b.getParent() != null) {
                b.getParent().revalidate();
            }
        }
    }

    private static Component named(Component c, String name) {
        if (name.equals(c.getName())) {
            return c;
        }
        if (c instanceof Container) {
            Container k = (Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component found = named(k.getComponentAt(i), name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /// Whether the content is fitted to the window rather than at a percentage.
    public boolean isFit() {
        return view instanceof DocumentView && ((DocumentView) view).isFitWidth();
    }

    // whole percents, so repeated steps do not drift
    private static float round(float z) {
        return Math.round(z * 100) / 100f;
    }

    /// The zoom as the control shows it, such as `125%` or `Fit`.
    public String label() {
        if (isFit()) {
            return FIT;
        }
        return Math.round(getZoom() * 100) + "%";
    }

    /// The menu's labels: every percentage, then Fit.
    public static String[] labels() {
        String[] out = new String[PERCENTS.length + 1];
        for (int i = 0; i < PERCENTS.length; i++) {
            out[i] = PERCENTS[i] + "%";
        }
        out[PERCENTS.length] = FIT;
        return out;
    }

    /// Picks an entry of `labels()`.
    ///
    /// #### Parameters
    ///
    /// - `index`: the entry
    public void choose(int index) {
        if (index >= PERCENTS.length) {
            fit();
        } else if (index >= 0) {
            setZoom(PERCENTS[index] / 100f);
        }
    }

    // the entry matching the zoom shown, -1 for a zoom between them
    private int checked() {
        if (isFit()) {
            return PERCENTS.length;
        }
        int p = Math.round(getZoom() * 100);
        for (int i = 0; i < PERCENTS.length; i++) {
            if (PERCENTS[i] == p) {
                return i;
            }
        }
        return -1;
    }

    /// The zoom button for a toolbar or status bar: shows the percentage and opens the menu of
    /// percentages and Fit.
    ///
    /// #### Returns
    ///
    /// the button, named `zoomControl`
    public Button button() {
        final Button b = new Button(label(), "StatusText");
        b.setName("zoomControl");
        b.setAccessibilityText("Zoom");
        b.addActionListener(e -> {
            Runnable[] actions = new Runnable[PERCENTS.length + 1];
            for (int i = 0; i < actions.length; i++) {
                final int n = i;
                actions[i] = () -> choose(n);
            }
            Shell.popup(b, labels(), checked(), actions);
        });
        // the one path every zoom takes to the button: a pinch, Cmd with the wheel, a page
        // width fit, an editor's own Zoom In or a fit after a resize, all tell the view's
        // zoom listeners, so the percentage shown is never stale
        com.codename1.ui.events.ActionListener follow = e -> refresh();
        if (view instanceof DataGrid) {
            ((DataGrid) view).addZoomListener(follow);
        } else if (view instanceof DocumentView) {
            ((DocumentView) view).addZoomListener(follow);
        } else if (view instanceof SlideView) {
            ((SlideView) view).addZoomListener(follow);
        } else if (view instanceof ArtView) {
            ((ArtView) view).addZoomListener(follow);
        }
        return b;
    }

    /// The View menu's zoom entries: Actual Size (Cmd+0), Zoom In, Zoom Out, Zoom to Fit and
    /// a Zoom submenu of the percentages.
    ///
    /// #### Parameters
    ///
    /// - `m`: the menus, inside the View menu
    public void menu(AppMenus m) {
        m.item("Actual Size", '0', AppMenus.CMD, this::actualSize)
                .item("Zoom In", '=', AppMenus.CMD, this::zoomIn)
                .item("Zoom Out", '-', AppMenus.CMD, this::zoomOut)
                .item("Zoom to Fit", '9', AppMenus.CMD, this::fit)
                .submenu("Zoom");
        String[] labels = labels();
        for (int i = 0; i < labels.length; i++) {
            final int n = i;
            m.item(labels[i], () -> choose(n));
        }
        m.end();
    }

    /// Adds the zoom commands an editor shares with the word processor: `view.zoom100`
    /// (Actual Size) and `view.zoom` (the percentages and Fit, or a percentage on the
    /// command line).
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    public void register(com.codenameone.office.commands.CommandSet set) {
        set.add(new com.codenameone.office.commands.OfficeCommand("view.zoom100", "View", "Zoom",
                "Actual size", (char) 0, a -> actualSize())
                .on(() -> !isFit() && Math.abs(getZoom() - 1) < 0.01f));
        set.add(new com.codenameone.office.commands.OfficeCommand("view.zoom", "View", "Zoom", "Zoom",
                (char) 0, a -> {
                    Runnable[] acts = new Runnable[PERCENTS.length + 1];
                    for (int i = 0; i < acts.length; i++) {
                        final int n = i;
                        acts[i] = () -> choose(n);
                    }
                    com.codenameone.office.commands.Ask.choose(a, "Zoom", labels(), checked(), acts);
                }).hide().arg("a percentage, or fit", v -> {
                    if (FIT.equalsIgnoreCase(v.trim())) {
                        fit();
                        return null;
                    }
                    float f = com.codenameone.office.commands.Ask.number(v, -1);
                    if (f < 25 || f > 400) {
                        return "Not a zoom: " + v;
                    }
                    setZoom(f / 100);
                    return null;
                }));
    }
}
