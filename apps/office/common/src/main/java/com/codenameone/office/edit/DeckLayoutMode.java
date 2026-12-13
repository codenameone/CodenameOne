/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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

import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.ui.ReorderList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Keynote's View > Edit Slide Layouts: the navigator lists the deck's layouts, the canvas
/// edits the selected one with each placeholder labelled by its role, and Done applies every
/// change to the deck as one undoable edit (`Presentation.withLayoutChanged`).
///
/// The edits go to a staging model of its own, whose slides are the layouts. The deck's
/// model never holds that copy, so autosave, the edit listeners and `DeckSync` see nothing
/// until Done, and Cancel leaves the deck exactly as it was.
final class DeckLayoutMode extends Container {
    private static final String KEY = "office.deck.layoutMode";

    private final SlideView live;
    private final PresentationModel model;
    private final PresentationModel staging;
    private final SlideView canvas;
    private final ReorderList navigator;
    private final DeckInspector inspector;
    // a navigator thumbnail's width
    private static final int THUMB_MM = 24;
    // the id of the master's row, the first, or null for a deck with no master
    private final String masterId;

    private DeckLayoutMode(SlideView live, PresentationModel model) {
        super(new BorderLayout());
        setUIID("Container");
        setName("deck.layoutMode");
        this.live = live;
        this.model = model;
        Presentation p = model.getPresentation();
        // the master, when the deck has one, is the first row, above the layouts that inherit it
        List<Slide> rows = new ArrayList<Slide>();
        if (p.getMaster() != null) {
            rows.add(p.getMaster());
        }
        rows.addAll(p.getLayouts());
        staging = new PresentationModel(p.withSlides(rows).withLayouts(null).withMaster(null));
        masterId = p.getMaster() == null ? null : p.getMaster().id;
        canvas = new SlideView(staging);
        // a layout has no speaker notes: their empty page showed under it like a second layout
        canvas.setNotesShown(false);
        // the canvas's own strip would list the same layouts a second time
        Component strip = ((BorderLayout) canvas.getLayout()).getWest();
        if (strip != null) {
            strip.setHidden(true);
        }
        navigator = new ReorderList("deck.layouts", new ReorderList.Listener() {
            @Override
            public void moved(int from, int to) {
                if (masterId != null && (from == 0 || to == 0)) {
                    // the master stays at the top
                    rows();
                    return;
                }
                List<Slide> l = new ArrayList<Slide>(staging.getPresentation().getSlides());
                l.add(to, l.remove(from));
                staging.setPresentation(staging.getPresentation().withSlides(l));
                select(to);
            }

            @Override
            public void selected(int index) {
                canvas.setSlideIndex(index);
            }
        });
        staging.addPresentationListener((m, before, after) -> rows());
        Container side = new Container(new BorderLayout());
        side.setUIID("DeckLayoutNavigator");
        side.add(BorderLayout.CENTER, navigator);
        // four equal cells, so every tool fits the navigator's width
        Container tools = new Container(new com.codename1.ui.layouts.GridLayout(1, 4));
        tools.add(tool("deck.layouts.add", "Add layout", FontImage.MATERIAL_ADD, this::add));
        tools.add(tool("deck.layouts.duplicate", "Duplicate layout", FontImage.MATERIAL_CONTENT_COPY,
                this::duplicate));
        tools.add(tool("deck.layouts.rename", "Rename layout", FontImage.MATERIAL_DRIVE_FILE_RENAME_OUTLINE,
                () -> {
                    Slide s = selected();
                    String n = s == null ? null : Ask.value("Rename layout", "Layout name", s.layout);
                    String err = n == null ? null : rename(n);
                    if (err != null) {
                        Ask.tell("Rename layout", err);
                    }
                }));
        tools.add(tool("deck.layouts.delete", "Delete layout", FontImage.MATERIAL_DELETE, this::delete));
        side.add(BorderLayout.SOUTH, tools);
        // as wide as a thumbnail with its grip, like the deck's slide strip, never so wide that
        // the canvas loses the middle of a small window
        side.setPreferredW(sideWidth());
        Container bar = new Container(new BorderLayout());
        bar.setUIID("DeckLayoutBar");
        bar.add(BorderLayout.CENTER, new Label("Editing slide layouts", "DeckLayoutBarTitle"));
        Container ends = new Container(new BoxLayout(BoxLayout.X_AXIS));
        Button cancel = new Button("Cancel");
        cancel.setName("deck.layouts.cancel");
        cancel.addActionListener(e -> cancel());
        Button done = new Button("Done");
        done.setName("deck.layouts.done");
        done.setUIID("RaisedButton");
        done.addActionListener(e -> done());
        ends.add(cancel).add(done);
        bar.add(BorderLayout.EAST, ends);
        add(BorderLayout.NORTH, bar);
        add(BorderLayout.WEST, side);
        add(BorderLayout.CENTER, canvas);
        // a placeholder's position, size and text style, in the same Format pane a slide uses
        inspector = DeckInspector.forLayouts(canvas, staging);
        add(BorderLayout.EAST, inspector.getDock());
        inspector.show(DeckInspector.FORMAT, null);
        rows();
    }

    private static int sideWidth() {
        com.codename1.ui.Display d = com.codename1.ui.Display.getInstance();
        return Math.min(d.convertToPixels(THUMB_MM + 12), Math.max(1, d.getDisplayWidth() / 4));
    }

    private static Button tool(String name, String tip, char icon, Runnable r) {
        Button b = new Button();
        b.setName(name);
        b.setUIID("FlatButton");
        FontImage.setMaterialIcon(b, icon);
        b.setTooltip(tip);
        b.setAccessibilityText(tip);
        b.addActionListener(e -> r.run());
        return b;
    }

    /// The mode open over this view, or null.
    static DeckLayoutMode current(SlideView live) {
        Object o = live.getClientProperty(KEY);
        return o instanceof DeckLayoutMode ? (DeckLayoutMode) o : null;
    }

    /// Opens the mode in place of the deck's view, or returns the one already open.
    ///
    /// #### Parameters
    ///
    /// - `live`: the deck's view
    /// - `model`: the deck's model
    /// - `layoutId`: the layout to select first, or null for the one the current slide uses
    static DeckLayoutMode open(SlideView live, PresentationModel model, String layoutId) {
        DeckLayoutMode m = current(live);
        if (m == null) {
            Container parent = live.getParent();
            m = new DeckLayoutMode(live, model);
            if (parent != null) {
                parent.replace(live, m, null);
                parent.revalidate();
            }
            live.putClientProperty(KEY, m);
            if (layoutId == null) {
                List<Slide> s = model.getPresentation().getSlides();
                int at = live.getSlideIndex();
                Slide l = at >= 0 && at < s.size() ? model.getPresentation().getLayout(s.get(at).layout) : null;
                layoutId = l == null ? null : l.id;
            }
        }
        m.select(Math.max(0, m.indexOf(layoutId)));
        return m;
    }

    /// The staging model the mode edits; its slides are the layouts.
    PresentationModel getStaging() {
        return staging;
    }

    /// The navigator listing the master and the layouts.
    ReorderList getNavigator() {
        return navigator;
    }

    /// The inspector docked beside the canvas.
    DeckInspector getInspector() {
        return inspector;
    }

    /// The canvas over the staging model.
    SlideView getCanvas() {
        return canvas;
    }

    private int indexOf(String id) {
        List<Slide> l = staging.getPresentation().getSlides();
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).id.equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /// The selected layout, or null when the deck has none.
    Slide selected() {
        List<Slide> l = staging.getPresentation().getSlides();
        int i = canvas.getSlideIndex();
        return i >= 0 && i < l.size() ? l.get(i) : null;
    }

    void select(int index) {
        int n = staging.getPresentation().getSlides().size();
        if (n == 0) {
            return;
        }
        int i = Math.max(0, Math.min(n - 1, index));
        canvas.setSlideIndex(i);
        navigator.setSelected(i);
        canvas.repaint();
    }

    private void rows() {
        Presentation p = staging.getPresentation();
        List<Component> rows = new ArrayList<Component>();
        int w = Math.max(40, sideWidth() - com.codename1.ui.Display.getInstance().convertToPixels(12));
        for (Slide s : p.getSlides()) {
            Container row = new Container(BoxLayout.yCenter());
            Image thumb = null;
            try {
                thumb = canvas.getRenderer().toImage(p, s, w);
            } catch (RuntimeException e) {
                // a layout the renderer cannot draw still gets its row and name
                thumb = null;
            }
            Label pic = new Label(thumb);
            pic.setUIID("DeckLayoutThumb");
            if (s.id.equals(masterId)) {
                row.add(new Label("Slide Master", "DeckLayoutName"));
            }
            // the row stretches what it holds: alone, the label's border ran past the image
            Container frame = new Container(new com.codename1.ui.layouts.FlowLayout(Component.CENTER));
            frame.setName("deck.layouts.thumb");
            frame.add(pic);
            row.add(frame).add(new Label(s.layout == null ? "" : s.layout, "DeckLayoutName"));
            rows.add(row);
        }
        navigator.setRows(rows);
        navigator.setSelected(canvas.getSlideIndex());
        // the rows are new components: without a layout pass an edit left the navigator blank
        navigator.revalidate();
    }

    private String unique(String base) {
        String n = base;
        for (int i = 2; nameTaken(n, null); i++) {
            n = base + " " + i;
        }
        return n;
    }

    private boolean nameTaken(String n, String exceptId) {
        for (Slide s : staging.getPresentation().getSlides()) {
            if (n.equals(s.layout) && !s.id.equals(exceptId)) {
                return true;
            }
        }
        return false;
    }

    // a fresh id from the deck's own counter, so a layout added here never takes an id the
    // deck already gave something
    private Slide insert(Slide l, int at) {
        Presentation p = staging.getPresentation();
        long[] next = {Math.max(p.nextId, model.getPresentation().nextId)};
        String id = "l" + next[0]++;
        List<SlideElement> els = new ArrayList<SlideElement>();
        for (SlideElement e : l.elements) {
            els.add(e.withId("e" + next[0]++));
        }
        Slide c = l.withId(id).withElements(els);
        List<Slide> list = new ArrayList<Slide>(p.getSlides());
        list.add(at, c);
        staging.setPresentation(p.withSlides(list).withNextId(next[0]));
        select(at);
        return c;
    }

    /// Adds a layout after the selected one: its background, none of its elements.
    void add() {
        Slide s = selected();
        Slide blank = new Slide("new", unique("Layout"), s == null ? null : s.background,
                new ArrayList<SlideElement>(), null, null, null, false);
        insert(blank, s == null ? 0 : canvas.getSlideIndex() + 1);
    }

    /// Duplicates the selected layout and selects the copy.
    void duplicate() {
        Slide s = selected();
        if (s != null) {
            insert(s.withLayout(unique(s.layout + " copy")), canvas.getSlideIndex() + 1);
        }
    }

    /// Renames the selected layout.
    ///
    /// #### Returns
    ///
    /// null, or why the name was refused
    String rename(String name) {
        Slide s = selected();
        String n = name == null ? "" : name.trim();
        if (s == null) {
            return "There is no layout to rename";
        }
        if (n.length() == 0) {
            return "A layout needs a name";
        }
        if (nameTaken(n, s.id)) {
            return "There is already a layout named " + n;
        }
        staging.setSlide(canvas.getSlideIndex(), s.withLayout(n));
        return null;
    }

    /// Deletes the selected layout; the slides that used it keep what they have.
    void delete() {
        int i = canvas.getSlideIndex();
        List<Slide> l = new ArrayList<Slide>(staging.getPresentation().getSlides());
        if (i < 0 || i >= l.size() || l.get(i).id.equals(masterId)) {
            return;
        }
        l.remove(i);
        staging.setPresentation(staging.getPresentation().withSlides(l));
        select(i);
    }

    /// Leaves the mode and applies every change as one edit of the deck.
    void done() {
        Presentation p = commit(model.getPresentation(), staging.getPresentation());
        close();
        if (p != model.getPresentation()) { //NOPMD CompareObjectsWithEquals - commit answers the deck itself when nothing changed
            model.setPresentation(p);
        }
    }

    /// Leaves the mode without changing the deck.
    void cancel() {
        close();
    }

    private void close() {
        live.putClientProperty(KEY, null);
        Container parent = getParent();
        if (parent != null) {
            parent.replace(this, live, null);
            parent.revalidate();
        }
    }

    /// The deck with the staged layouts: removed, changed, added and put in their order,
    /// matched by id so a renamed layout is the same layout. Slides follow every change.
    ///
    /// #### Parameters
    ///
    /// - `deck`: the deck now
    /// - `staged`: the staging deck, whose slides are the layouts
    ///
    /// #### Returns
    ///
    /// the new deck, or `deck` itself when nothing changed
    static Presentation commit(Presentation deck, Presentation staged) {
        Map<String, Slide> want = new HashMap<String, Slide>();
        Slide master = null;
        List<Slide> layouts = new ArrayList<Slide>();
        for (Slide s : staged.getSlides()) {
            if (deck.getMaster() != null && deck.getMaster().id.equals(s.id)) {
                master = s;
            } else {
                want.put(s.id, s);
                layouts.add(s);
            }
        }
        Presentation p = deck;
        if (staged.nextId > p.nextId) {
            p = p.withNextId(staged.nextId);
        }
        for (int i = p.getLayouts().size() - 1; i >= 0; i--) {
            if (!want.containsKey(p.getLayouts().get(i).id)) {
                p = p.withLayoutChanged(i, null);
            }
        }
        for (Slide s : layouts) {
            int at = -1;
            List<Slide> now = p.getLayouts();
            for (int i = 0; i < now.size(); i++) {
                if (now.get(i).id.equals(s.id)) {
                    at = i;
                }
            }
            if (at < 0) {
                p = p.withLayoutChanged(now.size(), s);
            } else if (!now.get(at).equals(s)) {
                p = p.withLayoutChanged(at, s);
            }
        }
        // the order the navigator left them in; this moves layouts and touches no slide
        Map<String, Slide> have = new HashMap<String, Slide>();
        for (Slide s : p.getLayouts()) {
            have.put(s.id, s);
        }
        List<Slide> order = new ArrayList<Slide>();
        for (Slide s : layouts) {
            order.add(have.get(s.id));
        }
        if (!order.equals(p.getLayouts())) {
            p = p.withLayouts(order);
        }
        // the master last, so its change reaches the layouts as they now are, and the slides
        if (master != null && !master.equals(p.getMaster())) {
            p = p.withMasterChanged(master);
        }
        return p == deck || (p.getLayouts() //NOPMD CompareObjectsWithEquals - no edit leaves the deck itself
               .equals(deck.getLayouts()) && p.getSlides().equals(deck.getSlides())
                && same(p.getMaster(), deck.getMaster())) ? deck : p;
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    // each placeholder labelled with its role over the canvas, as Keynote marks them
    @Override
    protected void paintGlass(Graphics g) {
        super.paintGlass(g);
        Slide s = selected();
        if (s == null) {
            return;
        }
        int ox = getX() - getAbsoluteX();
        int oy = getY() - getAbsoluteY();
        int color = g.getColor();
        int pad = com.codename1.ui.Display.getInstance().convertToPixels(0.6f);
        for (SlideElement e : s.elements) {
            String role = e instanceof ShapeElement ? ((ShapeElement) e).placeholder : null;
            if (role == null) {
                continue;
            }
            int[] at = canvas.toScreen(e.x, e.y);
            String text = roleLabel(role);
            int tw = g.getFont().stringWidth(text) + pad * 2;
            int th = g.getFont().getHeight() + pad;
            g.setColor(0x2f6bff);
            g.fillRect(at[0] + ox, at[1] + oy, tw, th);
            g.setColor(0xffffff);
            g.drawString(text, at[0] + ox + pad, at[1] + oy + pad / 2);
        }
        g.setColor(color);
    }

    /// The label a placeholder role is shown with.
    static String roleLabel(String role) {
        if ("title".equals(role) || "ctrTitle".equals(role)) {
            return "Title";
        }
        if ("subTitle".equals(role)) {
            return "Subtitle";
        }
        if ("body".equals(role) || "obj".equals(role)) {
            return "Body";
        }
        if ("dt".equals(role)) {
            return "Date";
        }
        if ("ftr".equals(role)) {
            return "Footer";
        }
        if ("sldNum".equals(role)) {
            return "Slide number";
        }
        if ("pic".equals(role)) {
            return "Media";
        }
        return role;
    }
}
