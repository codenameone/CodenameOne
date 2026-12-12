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

import com.codename1.components.SpanLabel;
import com.codename1.io.Preferences;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.LayeredLayout;
import com.codename1.ui.util.UITimer;
import java.util.ArrayList;
import java.util.List;

/// Plays a [Tour] over a form as coach marks: everything but the step's target is dimmed, a
/// callout beside the target says what it is, and Next, Back and Skip move through the
/// steps. Escape ends the tour too. The step reached is remembered, so the tour picks up
/// there the next time it is started.
///
/// The dimming is a shade in the form's own layered pane, over the whole window -- the
/// toolbar and the title bar drawn by the app included -- and under the callout. It takes no
/// presses, so the target stays usable, which is what a step that waits for the person to
/// act needs. Around the target it cuts a rounded hole with an accent ring, and the callout
/// points at it.
/// Targets are found by their component name, never by position; a step whose target is
/// not on screen is skipped.
public final class TourPlayer {
    /// The name of the callout, for tests and the accessibility tree.
    public static final String CALLOUT = "tour.callout";
    private static final String KEY = "office.tourPlayer";
    private static final String PREF = "office.tour.";
    private static final int TICK = 200;
    private static final int PENDING_TICKS = 5;
    // the shade's darkness, and the width of the ring around the hole, in pixels
    private static final int DIM_ALPHA = 140;
    private static final int RING = 3;

    private final Form form;
    private final Tour tour;
    private final Component shade = new Component() {
        @Override
        public void paint(Graphics g) {
            paintDim(g);
        }
    };
    private final Container callout = new Container(BoxLayout.y(), "PopupDialog");
    private final Label counter = new Label("", "SecondaryLabel");
    private final Label title = new Label("", "PanelTitle");
    private final SpanLabel body = new SpanLabel("");
    private final Button back = new Button("Back", "ToolLabel");
    private final Button next = new Button("Next", "ShareButton");
    private final Button skip = new Button("Skip tour", "ToolLabel");
    // Escape: on the desktop the port's back key, so it reaches the form as its back command
    private final com.codename1.ui.Command escape = com.codename1.ui.Command.create("Close", null, e -> exit());
    private com.codename1.ui.Command previousBack;
    private final ActionListener<ActionEvent> released = e -> CN.callSerially(this::check);
    private Container layer;
    private UITimer timer;
    private int index = -1;
    private int pending = -1;
    private int pendingDir;
    private int pendingTries;
    private boolean pendingPrepared;
    private int skipped;
    private Component target;
    private boolean showing;

    private TourPlayer(Form form, Tour tour) {
        this.form = form;
        this.tour = tour;
        shade.setName("tour.shade");
        // it paints the dim itself; a theme's opaque default background would hide the window
        shade.setUIID("Container");
        shade.getAllStyles().setBgTransparency(0);
        shade.getAllStyles().setBorder(com.codename1.ui.plaf.Border.createEmpty());
        // a layer passes a press on to what is under it unless the component there responds
        // to one: the shade must not, or the target it leaves bright takes no click
        shade.setFocusable(false);
        shade.setGrabsPointerEvents(false);
        callout.setName(CALLOUT);
        callout.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        callout.getAllStyles().setPadding(3, 3, 3, 3);
        counter.setName("tour.counter");
        title.setName("tour.title");
        body.setName("tour.body");
        back.setName("tour.back");
        next.setName("tour.next");
        skip.setName("tour.skip");
        for (Button b : new Button[] {back, next, skip}) {
            // not focusable, so the document keeps the keyboard; a layer passes a press on to
            // what is under it unless the component there responds, so these must say they do
            b.setFocusable(false);
            b.setGrabsPointerEvents(true);
        }
        back.addActionListener(e -> back());
        next.addActionListener(e -> next());
        skip.addActionListener(e -> exit());
        Container buttons = new Container(new BorderLayout());
        buttons.add(BorderLayout.WEST, skip);
        buttons.add(BorderLayout.EAST, BoxLayout.encloseXCenter(back, next));
        callout.add(counter).add(title).add(body).add(buttons);
    }

    /// Starts a tour where it was left, or from its first step when it was finished or never
    /// started. A tour already playing on the form ends first.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `tour`: the tour
    ///
    /// #### Returns
    ///
    /// the player
    public static TourPlayer resume(Form form, Tour tour) {
        int at = Preferences.get(PREF + tour.getId(), 0);
        return start(form, tour, at >= tour.getSteps().size() ? 0 : at);
    }

    /// Starts a tour at a step.
    ///
    /// #### Parameters
    ///
    /// - `form`: the editor's form
    /// - `tour`: the tour
    /// - `step`: the index of the first step shown
    ///
    /// #### Returns
    ///
    /// the player
    public static TourPlayer start(Form form, Tour tour, int step) {
        TourPlayer old = current(form);
        if (old != null) {
            old.exit();
        }
        TourPlayer p = new TourPlayer(form, tour);
        form.putClientProperty(KEY, p);
        p.open();
        p.show(Math.max(0, step), 1);
        return p;
    }

    /// The tour playing on a form, or null.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    ///
    /// #### Returns
    ///
    /// the player or null
    public static TourPlayer current(Form form) {
        if (form == null) {
            return null;
        }
        Object p = form.getClientProperty(KEY);
        return p instanceof TourPlayer ? (TourPlayer) p : null;
    }

    /// The step a tour was left at, as [#resume(Form, Tour)] would start it.
    ///
    /// #### Parameters
    ///
    /// - `tourId`: the tour's id
    ///
    /// #### Returns
    ///
    /// the remembered index, 0 when never started
    public static int remembered(String tourId) {
        return Preferences.get(PREF + tourId, 0);
    }

    /// Forgets where a tour was left.
    ///
    /// #### Parameters
    ///
    /// - `tourId`: the tour's id
    public static void forget(String tourId) {
        Preferences.delete(PREF + tourId);
    }

    /// The step shown now.
    ///
    /// #### Returns
    ///
    /// its index, or the number of steps once the tour has run out
    public int getIndex() {
        return index;
    }

    /// How many steps were passed over because their target was not on screen.
    ///
    /// #### Returns
    ///
    /// the count
    public int getSkipped() {
        return skipped;
    }

    /// Whether the tour is still on screen.
    ///
    /// #### Returns
    ///
    /// true while showing
    public boolean isShowing() {
        return showing;
    }

    /// The component the current step points at.
    ///
    /// #### Returns
    ///
    /// the target, or null
    public Component getTarget() {
        return target;
    }

    /// The tour.
    ///
    /// #### Returns
    ///
    /// the tour
    public Tour getTour() {
        return tour;
    }

    /// Moves to the next step, ending the tour after the last.
    public void next() {
        show(index + 1, 1);
    }

    /// Moves to the previous step.
    public void back() {
        if (index > 0) {
            show(index - 1, -1);
        }
    }

    /// Ends the tour, remembering the step it was at so it resumes there.
    public void exit() {
        if (!showing) {
            return;
        }
        showing = false;
        if (timer != null) {
            timer.cancel();
            timer = null;
        }
        if (form.getBackCommand() == escape) { //NOPMD CompareObjectsWithEquals - only the command this set
            form.setBackCommand(previousBack);
        }
        form.removePointerReleasedListener(released);
        if (callout.getParent() != null) {
            callout.remove();
        }
        if (shade.getParent() != null) {
            shade.remove();
        }
        if (form.getClientProperty(KEY) == this) { //NOPMD CompareObjectsWithEquals - this player's own entry
            form.putClientProperty(KEY, null);
        }
        form.repaint();
    }

    private void open() {
        showing = true;
        // the form's layered pane, not the content pane's: it covers the toolbar too, so the
        // whole window dims and nothing but the target stands out
        layer = form.getFormLayeredPane(TourPlayer.class, true);
        if (!(layer.getLayout() instanceof LayeredLayout)) {
            layer.setLayout(new LayeredLayout());
        }
        layer.add(shade);
        layer.add(callout);
        previousBack = form.getBackCommand();
        form.setBackCommand(escape);
        form.addPointerReleasedListener(released);
        timer = UITimer.timer(TICK, true, form, this::check);
    }

    // shows step i, passing over steps without a target in the direction moved. A step that
    // opens a panel or a menu first gets a few ticks for it to be laid out before it counts
    // as missing
    private void show(int i, int dir) {
        if (!showing) {
            return;
        }
        pending = -1;
        List<Tour.Step> steps = tour.getSteps();
        while (i >= 0 && i < steps.size()) {
            Tour.Step s = steps.get(i);
            if (s.getPrepare() != null) {
                // a panel still sliding in drops what is added to it meanwhile: the step is
                // prepared once the form has stopped animating
                pending = i;
                pendingDir = dir;
                pendingTries = 0;
                pendingPrepared = false;
                // after the press that moved here is done with: a menu opened during it
                // would close at once as a press outside it
                CN.callSerially(this::check);
                return;
            }
            Component c = find(form, s.getAnchor());
            if (c != null) {
                showFound(i, c);
                return;
            }
            skipped++;
            i += dir;
        }
        end(i);
    }

    private void end(int i) {
        if (i < 0) {
            // nothing before this step can be shown: stay where it was
            return;
        }
        index = tour.getSteps().size();
        Preferences.set(PREF + tour.getId(), index);
        exit();
    }

    private void showFound(int i, Component c) {
        index = i;
        target = c;
        reveal(c);
        Preferences.set(PREF + tour.getId(), i);
        fill(tour.getSteps().get(i), i, tour.getSteps().size());
    }

    // a target in a scrolling list (a long menu) is scrolled into view
    private static void reveal(Component c) {
        Container p = c.getParent();
        while (p != null) {
            if (p.isScrollableY()) {
                p.scrollComponentToVisible(c);
                return;
            }
            p = p.getParent();
        }
    }

    // a step waiting for its panel: shown once its target is laid out, passed over if it
    // never is
    private void retryPending() {
        Tour.Step s = tour.getSteps().get(pending);
        if (!pendingPrepared) {
            if (form.getAnimationManager() != null && form.getAnimationManager().isAnimating()
                    && pendingTries + 1 < PENDING_TICKS) {
                pendingTries++;
                return;
            }
            pendingPrepared = true;
            pendingTries = 0;
            s.getPrepare().run();
            form.revalidate();
        }
        Component c = find(form, s.getAnchor());
        if (c != null) {
            int i = pending;
            pending = -1;
            showFound(i, c);
            return;
        }
        pendingTries++;
        if (pendingTries >= PENDING_TICKS) {
            int i = pending + pendingDir;
            pending = -1;
            skipped++;
            if (i >= 0 && i < tour.getSteps().size()) {
                show(i, pendingDir);
            } else {
                end(i);
            }
        }
    }

    private void fill(Tour.Step s, int i, int n) {
        counter.setText((i + 1) + " of " + n);
        title.setText(s.getTitle());
        body.setText(s.getBody());
        back.setEnabled(i > 0);
        next.setText(i == n - 1 ? "Done" : "Next");
        place();
    }

    // the callout under its target, or above it when there is no room below
    private void place() {
        if (target == null || layer == null) {
            return;
        }
        // over a menu a step opened, whose layer was made after this one
        Container stack = layer.getParent();
        if (stack != null && stack.getComponentIndex(layer) != stack.getComponentCount() - 1) {
            stack.removeComponent(layer);
            stack.addComponent(layer);
            form.revalidate();
        }
        if (layer.getWidth() == 0 || layer.getHeight() == 0) {
            form.revalidate();
        }
        int gap = CN.convertToPixels(2);
        int w = Math.min(CN.convertToPixels(75), layer.getWidth() - 2 * gap);
        // the height the text takes at this width, then fixed, as Popover sizes itself
        callout.setPreferredSize(null);
        int inner = w - callout.getStyle().getHorizontalPadding() - CN.convertToPixels(2);
        body.setPreferredW(inner);
        int h = Math.min(callout.getPreferredH(), layer.getHeight() - 2 * gap);
        callout.setPreferredW(w);
        callout.setPreferredH(h);
        int ty = target.getAbsoluteY() - layer.getAbsoluteY();
        int below = layer.getHeight() - (ty + target.getHeight()) - 2 * gap;
        int y;
        if (h <= below || below >= ty - 2 * gap) {
            y = ty + target.getHeight() + gap;
        } else {
            y = ty - gap - h;
        }
        y = Math.max(gap, Math.min(y, layer.getHeight() - h - gap));
        int x = target.getAbsoluteX() - layer.getAbsoluteX() + target.getWidth() / 2 - w / 2;
        x = Math.max(gap, Math.min(x, layer.getWidth() - w - gap));
        ((LayeredLayout) layer.getLayout()).setInsets(callout, y + "px auto auto " + x + "px");
        layer.revalidate();
        form.repaint();
    }

    // runs every tick and after every release: moves on once a waiting step is done, and
    // follows a target that the layout moved or rebuilt
    void check() {
        if (!showing) {
            return;
        }
        if (pending >= 0) {
            retryPending();
            return;
        }
        if (index < 0 || index >= tour.getSteps().size()) {
            return;
        }
        Tour.Step s = tour.getSteps().get(index);
        if (s.getDone() != null && s.getDone().met()) {
            next();
            return;
        }
        Component c = find(form, s.getAnchor());
        if (c != null && (c != target || moved(c))) { //NOPMD CompareObjectsWithEquals - the same component
            target = c;
            place();
        }
    }

    private int lastX = -1;
    private int lastY = -1;

    private boolean moved(Component c) {
        boolean m = c.getAbsoluteX() != lastX || c.getAbsoluteY() != lastY;
        lastX = c.getAbsoluteX();
        lastY = c.getAbsoluteY();
        return m;
    }

    // The shade: the window dimmed but for a rounded hole around the target, an accent ring
    // around the hole, and the callout's arrow pointing at it. The callout paints over the
    // shade, so it needs no hole of its own: cutting one left its rounded corners undimmed.
    private void paintDim(Graphics g) {
        if (target == null) {
            return;
        }
        // from absolute coordinates to the ones this paint is translated to
        int ox = shade.getX() - shade.getAbsoluteX();
        int oy = shade.getY() - shade.getAbsoluteY();
        int pad = CN.convertToPixels(1);
        int[] hole = {target.getAbsoluteX() - pad + ox, target.getAbsoluteY() - pad + oy,
            target.getWidth() + 2 * pad, target.getHeight() + 2 * pad};
        int r = Math.min(CN.convertToPixels(1.5f), Math.min(hole[2], hole[3]) / 2);
        int alpha = g.getAlpha();
        int color = g.getColor();
        boolean aa = g.isAntiAliased();
        g.setColor(0x000000);
        g.setAlpha(DIM_ALPHA);
        List<int[]> dim = TourPlayer.subtract(shade.getX(), shade.getY(), shade.getWidth(), shade.getHeight(),
                hole, new int[4]);
        for (int[] d : dim) {
            g.fillRect(d[0], d[1], d[2], d[3]);
        }
        g.setAntiAliased(true);
        if (g.isShapeSupported()) {
            // the hole's corners are dimmed too, so the hole is rounded
            for (int[] c : roundedCorners(hole, r)) {
                GeneralPath p = new GeneralPath();
                p.moveTo(c[0], c[1]);
                p.lineTo(c[2], c[3]);
                p.quadTo(c[0], c[1], c[4], c[5]);
                p.closePath();
                g.fillShape(p);
            }
        }
        g.setAlpha(255);
        g.setColor(Appearance.isDark() ? 0x64a8ff : 0x0a66d8);
        for (int k = 0; k < RING; k++) {
            g.drawRoundRect(hole[0] - k, hole[1] - k, hole[2] + 2 * k - 1, hole[3] + 2 * k - 1, 2 * (r + k), 2 * (r + k));
        }
        paintArrow(g, ox, oy, hole);
        g.setAntiAliased(aa);
        g.setAlpha(alpha);
        g.setColor(color);
    }

    // a triangle from the callout's edge toward the target, in the callout's own colour
    private void paintArrow(Graphics g, int ox, int oy, int[] hole) {
        if (callout.getWidth() == 0 || callout.getHeight() == 0) {
            return;
        }
        int[] a = arrow(callout.getAbsoluteX() + ox, callout.getAbsoluteY() + oy, callout.getWidth(),
                callout.getHeight(), hole, CN.convertToPixels(1.5f), CN.convertToPixels(2.5f));
        if (a.length == 0) {
            return;
        }
        g.setColor(callout.getStyle().getBgColor());
        g.setAlpha(255);
        g.fillTriangle(a[0], a[1], a[2], a[3], a[4], a[5]);
    }

    /// The callout's arrow: a triangle on the edge of the callout that faces the hole, its tip
    /// toward the hole's middle, as {x0, y0, x1, y1, tipX, tipY}.
    ///
    /// #### Parameters
    ///
    /// - `x`, `y`, `w`, `h`: the callout
    /// - `hole`: the target's hole as {x, y, width, height}
    /// - `depth`: how far the tip stands out from the callout
    /// - `width`: the width of its base
    ///
    /// #### Returns
    ///
    /// the triangle, or an empty array when the callout overlaps the hole and has no edge facing it
    public static int[] arrow(int x, int y, int w, int h, int[] hole, int depth, int width) {
        int margin = width / 2 + depth;
        if (w < 2 * margin) {
            return new int[0];
        }
        int cx = Math.max(x + margin, Math.min(x + w - margin, hole[0] + hole[2] / 2));
        int half = width / 2;
        if (y >= hole[1] + hole[3]) {
            // below the target: the arrow on the top edge, pointing up
            int tip = Math.max(hole[1] + hole[3], y - depth);
            return new int[] {cx - half, y + 1, cx + half, y + 1, cx, tip};
        }
        if (y + h <= hole[1]) {
            int tip = Math.min(hole[1], y + h + depth);
            return new int[] {cx - half, y + h - 1, cx + half, y + h - 1, cx, tip};
        }
        return new int[0];
    }

    // the four corners outside a rounded rectangle of radius r, each as the corner and the two
    // points where the curve leaves the edges: {cornerX, cornerY, x1, y1, x2, y2}
    private static int[][] roundedCorners(int[] b, int r) {
        int x0 = b[0];
        int y0 = b[1];
        int x1 = b[0] + b[2];
        int y1 = b[1] + b[3];
        return new int[][] {
            {x0, y0, x0 + r, y0, x0, y0 + r},
            {x1, y0, x1, y0 + r, x1 - r, y0},
            {x1, y1, x1 - r, y1, x1, y1 - r},
            {x0, y1, x0, y1 - r, x0 + r, y1},
        };
    }

    /// A rectangle less two holes, as rectangles that cover what is left exactly once.
    ///
    /// #### Parameters
    ///
    /// - `x`, `y`, `w`, `h`: the rectangle
    /// - `a`: the first hole as {x, y, width, height}
    /// - `b`: the second hole
    ///
    /// #### Returns
    ///
    /// the pieces as {x, y, width, height}
    static List<int[]> subtract(int x, int y, int w, int h, int[] a, int[] b) {
        int[] ys = {y, y + h, a[1], a[1] + a[3], b[1], b[1] + b[3]};
        java.util.Arrays.sort(ys);
        List<int[]> out = new ArrayList<int[]>();
        for (int k = 0; k + 1 < ys.length; k++) {
            int y0 = Math.max(y, ys[k]);
            int y1 = Math.min(y + h, ys[k + 1]);
            if (y1 <= y0) {
                continue;
            }
            // the holes that cover this band, as x ranges in order
            int[][] cuts = new int[2][];
            int n = 0;
            for (int[] r : new int[][] {a, b}) {
                if (r[2] > 0 && r[3] > 0 && r[1] <= y0 && r[1] + r[3] >= y1) {
                    cuts[n++] = new int[] {r[0], r[0] + r[2]};
                }
            }
            if (n == 2 && cuts[1][0] < cuts[0][0]) {
                int[] t = cuts[0];
                cuts[0] = cuts[1];
                cuts[1] = t;
            }
            int from = x;
            for (int c = 0; c < n; c++) {
                int c0 = Math.max(from, cuts[c][0]);
                if (c0 > from) {
                    out.add(new int[] {from, y0, Math.min(c0, x + w) - from, y1 - y0});
                }
                from = Math.max(from, cuts[c][1]);
            }
            if (from < x + w) {
                out.add(new int[] {from, y0, x + w - from, y1 - y0});
            }
        }
        return out;
    }

    /// The first component on a form with a name that is shown and has a size, outside the
    /// tour's own callout.
    ///
    /// #### Parameters
    ///
    /// - `form`: the form
    /// - `name`: the component name
    ///
    /// #### Returns
    ///
    /// the component, or null
    public static Component find(Form form, String name) {
        Component c = find((Container) form, name);
        if (c == null) {
            // a tool the bar had no room for is in its ">>" menu: point at that
            Component gone = collapsed(form, name);
            if (gone != null) {
                Object into = gone.getClientProperty(com.codenameone.office.commands.CommandBar.COLLAPSED_INTO);
                if (into instanceof Component && ((Component) into).getWidth() > 0) {
                    return (Component) into;
                }
            }
        }
        return c;
    }

    private static Component collapsed(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName()) && k.getClientProperty(
                    com.codenameone.office.commands.CommandBar.COLLAPSED_INTO) != null) {
                return k;
            }
            if (k instanceof Container) {
                Component in = collapsed((Container) k, name);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }

    private static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (!k.isVisible() || CALLOUT.equals(k.getName())) {
                continue;
            }
            if (name.equals(k.getName()) && k.getWidth() > 0 && k.getHeight() > 0) {
                return k;
            }
            if (k instanceof Container) {
                Component in = find((Container) k, name);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }
}
