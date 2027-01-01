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
package com.codename1.codevisualizer;

import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.ScrollSurface;
import com.codename1.ui.geom.Dimension;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The two pictures of one screen, before and after: side by side, with a line to drag across,
/// faded over each other, or only what differs.
///
/// Both pictures are always shown at one scale and move together, so what is zoomed into on one
/// side is what the other shows as well: pinch, Control or Command with the wheel, or a double
/// click zooms, a drag or the wheel moves. The bar between two pictures is dragged to give one
/// of them more room. A component that changed is outlined in the colour of what happened to it,
/// and whatever the pointer is over is explained beside it. `LayoutTools` has what positions are
/// checked with: a grid, rulers with guides, and measuring.
final class ScreenCompare extends ScrollSurface {
    static final String SIDE = "Side by Side";
    static final String SLIDER = "Slider";
    static final String OVERLAY = "Overlay";
    static final String DIFFERENCE = "Difference";
    static final String[] MODES = {SIDE, SLIDER, OVERLAY, DIFFERENCE};

    /// How many pixels of the screen one of the picture gets at most: enough to count them.
    private static final float MOST = 16f;

    /// Hears about the change clicked, or null for a click on nothing that changed.
    interface PickListener {
        void picked(String changeId);
    }

    /// What can have happened to a component, each with an outline of its own colour.
    enum Kind {
        NEW("New"), REMOVED("Removed"), CHANGED("Changed"), PLACED("Moved or resized"), VARIES("Not steady");

        final String title;

        Kind(String title) {
            this.title = title;
        }

        /// Of the `kind` the report gives a change.
        static Kind of(String kind) {
            return "added".equals(kind) ? NEW : "removed".equals(kind) ? REMOVED
                    : "moved".equals(kind) || "resized".equals(kind) ? PLACED : CHANGED;
        }

        int color() {
            return this == NEW ? Theme.added() : this == REMOVED ? Theme.removed() : this == CHANGED
                    ? Theme.modified() : Theme.muted();
        }
    }

    /// One change, where it is on either picture; a side it is not on is null.
    static final class Mark {
        final String id;
        final Kind kind;
        /// What to say when the pointer is over it: the component, then a line for each thing.
        final List<String> says;
        final int[] before;
        final int[] after;
        /// Whether it only follows from the change `id` names, which made room or took some.
        final boolean follows;
        /// What else became of the same component, or null.
        Mark also;

        Mark(String id, Kind kind, List<String> says, int[] before, int[] after, boolean follows) {
            this.id = id;
            this.kind = kind;
            this.says = says;
            this.before = before;
            this.after = after;
            this.follows = follows;
        }

        /// Whether this is what happened to a component, rather than what came of it.
        private boolean isCloserThan(Mark other) {
            return other.follows == follows ? other.kind == Kind.PLACED && kind != Kind.PLACED : other.follows;
        }
    }

    /// A component of the screen, changed or not.
    static final class Part {
        final String what;
        final int[] box;
        /// What it is known by on either side, unless that is what changed.
        final String key;
        /// Top, right, bottom and left.
        final int[] padding;
        final int[] margin;
        /// The component it is in, or null.
        final Part in;

        Part(String what, int[] box, String key, int[] padding, int[] margin, Part in) {
            this.what = what;
            this.box = box;
            this.key = key;
            this.padding = padding;
            this.margin = margin;
            this.in = in;
        }

        boolean isPartOf(Part other) {
            for (Part p = this; p != null; p = p.in) {
                if (p == other) { // NOPMD CompareObjectsWithEquals - the very same component
                    return true;
                }
            }
            return false;
        }

        /// The nearest around it that is larger, which is what it has a distance to; or null.
        Part around() {
            Part p = in;
            while (p != null && Arrays.equals(p.box, box)) {
                p = p.in;
            }
            return p;
        }
    }

    /// What is dragged: nothing, the bar between the pictures, the line across, the fade, a guide,
    /// or what is measured from one point to another.
    private enum Grip { NONE, BAR, LINE, FADE, GUIDE, RULE }

    private Image before;
    private Image after;
    private Image diff;
    /// Whether the pictures are of an animation under way, where nothing is yet where its outline is.
    private boolean moving;
    private final List<Mark> marks;
    private final Set<Kind> outlined;
    private final String mode;
    private final String screen;
    /// What is to be in the middle once the size of this is known, as `middle` has it; else null.
    private float[] focus;
    private final PickListener listener;
    private List<Part> partsBefore = new ArrayList<Part>();
    private List<Part> partsAfter = new ArrayList<Part>();
    private String picked;
    /// How far across the line or the fade is, 0 to 1.
    private float at = 0.5f;
    /// How much of the width the picture on the left has.
    private float share = 0.5f;
    /// 1 shows the whole picture.
    private float zoom = 1;
    private Grip grip = Grip.NONE;
    private LayoutTools tools = new LayoutTools();
    /// The guide that is moved.
    private LayoutTools.Guide held;
    /// Clicked while measuring, and on which side: distances are from this one.
    private Part anchor;
    /// What `anchor` was while it is not known what the picture consists of.
    private Part lost;
    private boolean anchorAfter;
    /// `{x, y, x, y}` in pixels of the picture, or null.
    private int[] rule;
    private int pointX = -1;
    private int pointY = -1;
    /// Whether the pointer that was over this moves the pictures now, which nothing is said about.
    private boolean panning;
    /// Where a measured line or a guide was let go of. A note there would be on top of what was just
    /// placed, so the pointer has to go on a little first.
    private int[] ended;

    /// @param outlined the kinds of changes to outline, read on every paint
    ScreenCompare(String screen, Image before, Image after, Image diff, List<Mark> marks, Set<Kind> outlined,
                  String mode, PickListener listener) {
        this.screen = screen;
        this.before = before;
        this.after = after;
        this.diff = diff;
        this.marks = marks;
        this.outlined = outlined;
        this.listener = listener;
        // A screen on one side only has nothing to wipe over, and no difference to show.
        boolean both = before != null && after != null;
        this.mode = DIFFERENCE.equals(mode) ? diff == null ? SIDE : mode : both ? mode : SIDE;
        setUIID("VizCompare");
        setName("Screen comparison");
    }

    String getMode() {
        return mode;
    }

    /// Shows another moment of the same screen, as large and in the same place.
    void setPictures(Image ofBefore, Image ofAfter, Image difference, boolean isMoving) {
        before = ofBefore;
        after = ofAfter;
        diff = difference;
        moving = isMoving;
        pointAgain();
        repaint();
    }

    private List<Mark> outlines() {
        return moving ? new ArrayList<Mark>() : marks;
    }

    void setTools(LayoutTools to) {
        tools = to;
        toolsChanged();
    }

    /// After something was switched on or off in them.
    void toolsChanged() {
        if (!tools.isMeasuring()) {
            anchor = null;
            lost = null;
            rule = null;
        }
        refreshLayout();
        repaint();
    }

    Part getAnchor() {
        return anchor;
    }

    int[] getRule() {
        return rule == null ? new int[0] : rule.clone();
    }

    List<Mark> getMarks() {
        return marks;
    }

    int getPartCount() {
        return partsBefore.size() + partsAfter.size();
    }

    void setParts(List<Part> ofBefore, List<Part> ofAfter) {
        partsBefore = ofBefore;
        partsAfter = ofAfter;
        followAnchor();
        pointAgain();
        repaint();
    }

    /// Measures from the same component in another frame, where it can be elsewhere. While a film plays nobody
    /// knows what a frame consists of: what was clicked is then kept for the next one of which it is known.
    private void followAnchor() {
        Part from = anchor == null ? lost : anchor;
        if (from == null) {
            return;
        }
        List<Part> there = anchorAfter ? partsAfter : partsBefore;
        anchor = null;
        for (Part p : there) {
            if (p == from || anchor == null && p.key.equals(from.key)) { // NOPMD CompareObjectsWithEquals - the very same component
                anchor = p;
            }
        }
        lost = anchor == null && there.isEmpty() ? from : null;
    }

    /// Marks a change, and moves to it when it is outside what can be seen.
    void pick(String id) {
        picked = id;
        for (Mark m : marks) {
            if (m.id.equals(id) && !m.follows) {
                reveal(m);
            }
        }
        repaint();
    }

    String getPicked() {
        return picked;
    }

    /// Shows what another comparison of the same screen showed: as large, and with the same in the middle.
    void like(ScreenCompare other) {
        focus = other.focus != null ? other.focus : other.zoom > 1 ? other.middle() : null;
        share = other.share;
        picked = other.picked;
        anchor = other.anchor;
        lost = other.lost;
        anchorAfter = other.anchorAfter;
        rule = other.rule;
        setParts(other.partsBefore, other.partsAfter);
    }

    @Override
    protected Dimension calcPreferredSize() {
        return new Dimension(Theme.px(80), Theme.px(80));
    }

    // ------------------------------------------------------------------ geometry

    private boolean isPair() {
        return SIDE.equals(mode) && before != null && after != null;
    }

    private Image image(boolean ofAfter) {
        return DIFFERENCE.equals(mode) ? diff : ofAfter ? after : before;
    }

    private int captionHeight() {
        return getStyle().getFont().getHeight() + Theme.px(1.5f);
    }

    private static int gap() {
        return Theme.px(3);
    }

    /// Where one side is shown, `{x, y, width, height}` in this component. The picture is
    /// larger than that once it is zoomed.
    int[] pane(boolean ofAfter) {
        int gap = gap();
        int ruler = beside();
        int top = gap + captionHeight() + above();
        int height = Math.max(1, getHeight() - top - gap);
        if (!isPair()) {
            return new int[]{gap + ruler, top, Math.max(1, getWidth() - 2 * gap - ruler), height};
        }
        int room = room();
        int left = Math.max(1, (int) (room * share));
        return ofAfter ? new int[]{2 * (gap + ruler) + left, top, Math.max(1, room - left), height}
                : new int[]{gap + ruler, top, left, height};
    }

    /// How wide two pictures can be together.
    private int room() {
        return Math.max(1, getWidth() - 3 * gap() - 2 * beside());
    }

    /// The room a ruler takes above a picture, and to the left of it.
    private int above() {
        return tools.isRulers() ? LayoutTools.above(getStyle().getFont()) : 0;
    }

    private int beside() {
        return tools.isRulers() ? LayoutTools.beside(getStyle().getFont()) : 0;
    }

    /// Where the words over a picture are.
    private int captionY() {
        return pane(true)[1] - above() - captionHeight();
    }

    /// Screen pixels to a pixel of either picture: one scale for both, or they could not be
    /// compared. The one with more room is what fits.
    private float scale() {
        int width = 1;
        int height = 1;
        for (Image img : new Image[]{image(false), image(true)}) {
            if (img != null) {
                width = Math.max(width, img.getWidth());
                height = Math.max(height, img.getHeight());
            }
        }
        int room = Math.max(pane(false)[2], pane(true)[2]);
        float fit = Math.min(3f, Math.min(room / (float) width, pane(true)[3] / (float) height));
        return Math.min(Math.max(fit, MOST), fit * zoom);
    }

    /// Where a picture is drawn, `{x, y, width, height}` in this component; `pane` is the part
    /// of that which can be seen.
    int[] frame(boolean ofAfter) {
        Image img = image(ofAfter);
        int[] p = pane(ofAfter);
        if (img == null) {
            return new int[]{p[0], p[1], 0, 0};
        }
        float scale = scale();
        int w = Math.max(1, (int) (img.getWidth() * scale));
        int h = Math.max(1, (int) (img.getHeight() * scale));
        int x = w <= p[2] ? p[0] + (p[2] - w) / 2 : p[0] - Math.max(0, Math.min(w - p[2], getOffsetX()));
        int y = h <= p[3] ? p[1] : p[1] - Math.max(0, Math.min(h - p[3], getOffsetY()));
        return new int[]{x, y, w, h};
    }

    /// The part of a picture that can be seen.
    private int[] seen(boolean ofAfter) {
        int[] f = frame(ofAfter);
        int[] p = pane(ofAfter);
        int x = Math.max(f[0], p[0]);
        int y = Math.max(f[1], p[1]);
        return new int[]{x, y, Math.max(0, Math.min(f[0] + f[2], p[0] + p[2]) - x),
            Math.max(0, Math.min(f[1] + f[3], p[1] + p[3]) - y)};
    }

    @Override
    protected void layoutSurface(int width, int height) {
        // Everything is worked out from the size when it is asked for, except what was to be in the middle.
        if (focus == null || width <= 1 || height <= 1) {
            return;
        }
        float[] on = focus;
        focus = null;
        zoom = 1;
        float fit = scale();
        zoom = Math.max(1, Math.min(Math.max(1, MOST / fit), on[0] / fit));
        int[] p = pane(side());
        setOffsets(Math.round(on[1] * scale()) - p[2] / 2, Math.round(on[2] * scale()) - p[3] / 2);
    }

    /// The side a place in the pictures is taken from: they are moved together.
    private boolean side() {
        return image(true) != null;
    }

    /// `{scale, x, y}`: how large the pictures are, and the pixel of them in the middle. Each way of comparing
    /// has another room for a picture, so neither the zoom nor the offsets mean the same in two of them.
    private float[] middle() {
        int[] f = frame(side());
        int[] p = pane(side());
        float scale = scale();
        return new float[]{scale, (p[0] + p[2] / 2 - f[0]) / scale, (p[1] + p[3] / 2 - f[1]) / scale};
    }

    /// As far as the narrower side has to move to reach the end of its picture.
    private int overflow(int index) {
        int most = 0;
        for (int side = 0; side < 2; side++) {
            Image img = image(side == 1);
            if (img != null) {
                int size = (int) ((index == 2 ? img.getWidth() : img.getHeight()) * scale());
                most = Math.max(most, size - pane(side == 1)[index]);
            }
        }
        return most;
    }

    @Override
    protected int getContentWidth() {
        return getWidth() + overflow(2);
    }

    @Override
    protected int getContentHeight() {
        return getHeight() + overflow(3);
    }

    private static boolean isIn(int[] r, int x, int y) {
        return x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3];
    }

    /// `box`, in pixels of the picture, as it is drawn.
    private int[] placed(int[] box, boolean ofAfter) {
        int[] f = frame(ofAfter);
        Image img = image(ofAfter);
        float sx = f[2] / (float) img.getWidth();
        float sy = f[3] / (float) img.getHeight();
        // The edges, and the size from those: a size rounded by itself ends short of the component.
        int x = Math.round(box[0] * sx);
        int y = Math.round(box[1] * sy);
        return new int[]{f[0] + x, f[1] + y, Math.max(2, Math.round((box[0] + box[2]) * sx) - x),
            Math.max(2, Math.round((box[1] + box[3]) * sy) - y)};
    }

    /// Where the line across is, in this component.
    private int lineX() {
        int[] s = seen(true);
        return s[0] + (int) (s[2] * at);
    }

    /// Whether `x, y` is on a picture, and shows that side there.
    private boolean shows(boolean ofAfter, int x, int y) {
        if ((ofAfter ? after : before) == null || !isIn(seen(ofAfter), x, y)) {
            return false;
        }
        return !SLIDER.equals(mode) || ofAfter == x >= lineX();
    }

    /// `x, y` of this component in pixels of the picture.
    private int[] inPicture(boolean ofAfter, int x, int y) {
        int[] f = frame(ofAfter);
        float scale = scale(ofAfter);
        return new int[]{(int) Math.floor((x - f[0]) / scale), (int) Math.floor((y - f[1]) / scale)};
    }

    /// The same for an edge: the nearest line between two pixels.
    private int lineAt(boolean ofAfter, int x, int y, int axis) {
        return Math.round(((axis == 0 ? x : y) - frame(ofAfter)[axis]) / scale(ofAfter));
    }

    /// How large a pixel of a picture is drawn.
    private float scale(boolean ofAfter) {
        Image img = image(ofAfter);
        return img == null ? 1 : frame(ofAfter)[2] / (float) Math.max(1, img.getWidth());
    }

    /// The side whose picture is at `x, y`, where there is one: the one after where both are.
    private boolean isAfter(int x, int y) {
        return shows(true, x, y) || !shows(false, x, y) && (isPair() ? x >= barX() : after != null);
    }

    /// The other picture's `p`, or null when it is not on that.
    private Part other(Part p, boolean ofAfter) {
        int[] box = null;
        for (Mark m : outlines()) {
            int[] here = ofAfter ? m.after : m.before;
            int[] there = ofAfter ? m.before : m.after;
            if (here != null && there != null && Arrays.equals(here, p.box) && p.what.equals(called(m, ofAfter))) {
                box = there;
            }
        }
        for (Part o : ofAfter ? partsBefore : partsAfter) {
            if (box == null ? o.key.equals(p.key) : Arrays.equals(o.box, box)) {
                return o;
            }
        }
        return null;
    }

    /// What the component of a change is called on a side: the first there with its box.
    private String called(Mark m, boolean ofAfter) {
        for (Part p : ofAfter ? partsAfter : partsBefore) {
            if (Arrays.equals(p.box, ofAfter ? m.after : m.before)) {
                return p.what;
            }
        }
        return "";
    }

    /// The change at `x, y` in this component: of what is seen there, or else of the nearest around it.
    Mark markAt(int x, int y) {
        Mark best = null;
        for (int side = 1; side >= 0; side--) {
            if (!shows(side == 1, x, y)) {
                continue;
            }
            Part top = topAt(side == 1, x, y);
            Mark m = top == null ? smallestAt(side == 1, x, y) : null;
            for (Part p = top; p != null && m == null; p = p.in) {
                m = markOf(p.box, side == 1);
            }
            // Where both pictures are seen, one side has what the other does not.
            if (m != null && (best == null || area(m, side == 1) < area(best, side == 0))) {
                best = m;
            }
        }
        return best;
    }

    private static long area(Mark m, boolean ofAfter) {
        int[] box = ofAfter ? m.after : m.before;
        return box == null ? Long.MAX_VALUE : (long) box[2] * box[3];
    }

    /// What happened to the component in `box`. A container that has the size of what it holds was often
    /// only resized with that, so of two as large it is the one that was changed itself.
    private Mark markOf(int[] box, boolean ofAfter) {
        Mark best = null;
        for (Mark m : outlines()) {
            if (Arrays.equals(box, ofAfter ? m.after : m.before) && (best == null || m.isCloserThan(best))) {
                best = m;
            }
        }
        return best;
    }

    /// While the components are not known yet: the smallest, since a changed container is under
    /// everything it holds.
    private Mark smallestAt(boolean ofAfter, int x, int y) {
        Mark best = null;
        for (Mark m : outlines()) {
            int[] box = ofAfter ? m.after : m.before;
            if (box != null && isIn(placed(box, ofAfter), x, y) && (best == null || area(m, ofAfter)
                    < area(best, ofAfter) || area(m, ofAfter) == area(best, ofAfter) && m.isCloserThan(best))) {
                best = m;
            }
        }
        return best;
    }

    /// The component at `x, y`, changed or not.
    Part partAt(int x, int y) {
        Part best = null;
        for (int side = 1; side >= 0 && best == null; side--) {
            best = shows(side == 1, x, y) ? topAt(side == 1, x, y) : null;
        }
        return best;
    }

    /// The component that is seen at `x, y`: the last one painted there. What has scrolled under a bar
    /// is there as well, but not to be seen, and the same goes for what is outside of its container.
    private Part topAt(boolean ofAfter, int x, int y) {
        List<Part> parts = ofAfter ? partsAfter : partsBefore;
        for (int i = parts.size() - 1; i >= 0; i--) {
            Part p = parts.get(i);
            while (p != null && isIn(placed(p.box, ofAfter), x, y)) {
                p = p.in;
            }
            if (p == null) {
                return parts.get(i);
            }
        }
        return null;
    }

    /// What is at `x, y`, for a question about it.
    Map<String, Object> describe(int x, int y) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("type", "screen");
        m.put("screen", screen);
        Mark mark = markAt(x, y);
        Part part = partAt(x, y);
        if (mark != null) {
            m.put("change", mark.id);
            m.put("text", join(mark.says));
        } else if (part != null) {
            m.put("text", part.what);
        }
        return m;
    }

    private static String join(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String s : lines) {
            b.append(b.length() == 0 ? "" : "; ").append(s);
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ zoom

    float getZoom() {
        return zoom;
    }

    /// Zooms about the middle.
    void setZoom(float to) {
        zoomBy(to / zoom, getWidth() / 2, getHeight() / 2);
    }

    /// The whole picture again.
    void fit() {
        zoom = 1;
        scrollTo(0, 0);
        refreshLayout();
        pointAgain();
        repaint();
    }

    /// The pointer stayed where it was and the pictures did not: something else is under it.
    private void pointAgain() {
        if (pointX >= 0) {
            hoverAt(pointX, pointY);
        }
    }

    @Override
    protected void scrollChanged() {
        super.scrollChanged();
        pointAgain();
    }

    @Override
    public void pointerDragged(int x, int y) {
        int fromX = getOffsetX();
        int fromY = getOffsetY();
        super.pointerDragged(x, y);
        if (pointX >= 0 && !isEditInProgress() && (fromX != getOffsetX() || fromY != getOffsetY())) {
            panning = true;
            pointX = -1;
            repaint();
        }
    }

    @Override
    public void pointerReleased(int x, int y) {
        super.pointerReleased(x, y);
        if (panning) {
            panning = false;
            hoverAt(x - getAbsoluteX(), y - getAbsoluteY());
        }
    }

    @Override
    protected boolean zoomBy(float factor, int x, int y) {
        boolean ofAfter = !isPair() || x >= barX();
        int[] f = frame(ofAfter);
        int[] p = pane(ofAfter);
        float px = (x - f[0]) / (float) Math.max(1, f[2]);
        float py = (y - f[1]) / (float) Math.max(1, f[3]);
        float fit = scale() / zoom;
        zoom = Math.max(1, Math.min(Math.max(1, MOST / fit), zoom * factor));
        // What was under the pointer stays there.
        int[] g = frame(ofAfter);
        setOffsets((int) (px * g[2]) - (x - p[0]), (int) (py * g[3]) - (y - p[1]));
        refreshLayout();
        pointAgain();
        repaint();
        return true;
    }

    private void reveal(Mark m) {
        boolean ofAfter = m.after != null && after != null;
        int[] box = ofAfter ? m.after : m.before;
        if (box == null || zoom <= 1 || image(ofAfter) == null) {
            return;
        }
        int[] r = placed(box, ofAfter);
        int[] p = pane(ofAfter);
        if (!isIn(p, r[0], r[1]) || !isIn(p, r[0] + r[2] - 1, r[1] + r[3] - 1)) {
            int[] f = frame(ofAfter);
            scrollTo(r[0] - f[0] + r[2] / 2 - p[2] / 2, r[1] - f[1] + r[3] / 2 - p[3] / 2);
        }
    }

    // ------------------------------------------------------------------ input

    /// What a drag from `x, y` moves. Where a picture that is not zoomed has nowhere to go, the
    /// line and the fade can be taken hold of anywhere.
    private Grip gripAt(int x, int y) {
        int near = handle();
        if (rulerAt(x, y) >= 0 || guideAt(x, y) != null) {
            return Grip.GUIDE;
        }
        // While measuring a drag on a picture measures.
        boolean measures = tools.isMeasuring() && (shows(false, x, y) || shows(true, x, y));
        boolean still = !measures && overflow(2) <= 0 && overflow(3) <= 0;
        if (isPair() && Math.abs(x - barX()) <= Math.max(near, gap() / 2)) {
            return Grip.BAR;
        }
        if (SLIDER.equals(mode) && (still || Math.abs(x - lineX()) <= near)) {
            return Grip.LINE;
        }
        if (OVERLAY.equals(mode) && (still || y < pane(true)[1] - above())) {
            return Grip.FADE;
        }
        return measures ? Grip.RULE : Grip.NONE;
    }

    /// The ruler at `x, y`: 0 for the one above a picture, 1 for the one beside it, -1 for none.
    private int rulerAt(int x, int y) {
        for (int side = isPair() || after == null ? 0 : 1; side < (after == null ? 1 : 2) && tools.isRulers(); side++) {
            int[] s = seen(side == 1);
            if (isIn(new int[]{s[0], s[1] - above(), s[2], above()}, x, y)) {
                return 0;
            }
            if (isIn(new int[]{s[0] - beside(), s[1], beside(), s[3]}, x, y)) {
                return 1;
            }
        }
        return -1;
    }

    /// The guide at `x, y`, or null.
    private LayoutTools.Guide guideAt(int x, int y) {
        boolean ofAfter = isAfter(x, y);
        if (!tools.isRulers() || !isIn(seen(ofAfter), x, y)) {
            return null;
        }
        int[] f = frame(ofAfter);
        LayoutTools.Guide best = null;
        float least = Theme.px(1);
        for (LayoutTools.Guide one : tools.getGuides()) {
            int axis = one.across ? 1 : 0;
            float off = Math.abs(f[axis] + one.at * scale(ofAfter) - (axis == 0 ? x : y));
            if (off <= least) {
                best = one;
                least = off;
            }
        }
        return best;
    }

    /// The edge a guide or a measured line keeps to when it comes near one.
    private int snapped(boolean ofAfter, int x, int y, int axis) {
        return LayoutTools.snap(lineAt(ofAfter, x, y, axis), axis, ofAfter ? partsAfter : partsBefore,
                Math.min(6, Theme.px(1) / scale(ofAfter)));
    }

    /// How far from the middle of a bar or a line the pointer still takes hold of it.
    private static int handle() {
        return Theme.px(3);
    }

    /// The middle of the bar between two pictures.
    private int barX() {
        return pane(true)[0] - beside() - gap() / 2;
    }

    @Override
    protected boolean editStarted(int x, int y, EditTrigger trigger) {
        grip = gripAt(x, y);
        pointX = x;
        pointY = y;
        boolean ofAfter = isAfter(x, y);
        if (grip == Grip.GUIDE) {
            held = guideAt(x, y);
            if (held == null) {
                held = new LayoutTools.Guide(rulerAt(x, y) == 0, -1);
                tools.getGuides().add(held);
            }
        } else if (grip == Grip.RULE) {
            int fromX = snapped(ofAfter, x, y, 0);
            int fromY = snapped(ofAfter, x, y, 1);
            rule = new int[]{fromX, fromY, fromX, fromY};
        }
        return grip != Grip.NONE;
    }

    @Override
    protected void editMoved(int x, int y) {
        pointX = x;
        pointY = y;
        boolean ofAfter = isAfter(x, y);
        if (grip == Grip.BAR) {
            share = Math.max(0.1f, Math.min(0.9f, (x - gap() * 1.5f - beside()) / room()));
            refreshLayout();
        } else if (grip == Grip.GUIDE) {
            held.at = snapped(ofAfter, x, y, held.across ? 1 : 0);
        } else if (grip == Grip.RULE) {
            rule[2] = snapped(ofAfter, x, y, 0);
            rule[3] = snapped(ofAfter, x, y, 1);
            // Nobody draws a line that is perfectly level, and next to everybody wants one.
            float level = Theme.px(1) / scale(ofAfter);
            if (Math.abs(rule[3] - rule[1]) < level && Math.abs(rule[2] - rule[0]) > level) {
                rule[3] = rule[1];
            } else if (Math.abs(rule[2] - rule[0]) < level && Math.abs(rule[3] - rule[1]) > level) {
                rule[2] = rule[0];
            }
        } else {
            slideTo(x);
        }
        repaint();
    }

    @Override
    protected void editEnded(boolean committed) {
        if (grip == Grip.GUIDE) {
            // Taken off the picture, back onto the ruler it came from, it is gone. What is off the picture that can
            // be seen is still on the whole one when that is enlarged.
            Image img = image(true) == null ? image(false) : image(true);
            int[] s = seen(isAfter(pointX, pointY));
            boolean off = held.across ? pointY < s[1] || pointY >= s[1] + s[3]
                    : pointX < s[0] || pointX >= s[0] + s[2];
            if (off || held.at <= 0 || held.at >= (held.across ? img.getHeight() : img.getWidth())) {
                tools.getGuides().remove(held);
            }
            held = null;
        }
        ended = grip == Grip.RULE || grip == Grip.GUIDE ? new int[]{pointX, pointY} : null;
        grip = Grip.NONE;
        // What was pointed at is from before the drag, and nothing moves the pointer after it.
        pointAgain();
        repaint();
    }

    @Override
    protected boolean isEditAutoScroll(int x, int y) {
        return false;
    }

    @Override
    protected void tapped(int x, int y, boolean doubleTap) {
        if (doubleTap && (shows(false, x, y) || shows(true, x, y))) {
            if (zoom > 1.01f) {
                fit();
            } else {
                zoomBy(3, x, y);
            }
            return;
        }
        Grip on = gripAt(x, y);
        if (on == Grip.GUIDE) {
            return;
        }
        if (on == Grip.RULE) {
            Part p = partAt(x, y);
            boolean same = p == anchor; // NOPMD CompareObjectsWithEquals - the very same component
            anchor = same || rule != null ? null : p;
            lost = null;
            anchorAfter = isAfter(x, y);
            rule = null;
            repaint();
            return;
        }
        Mark m = markAt(x, y);
        if (m == null && on != Grip.NONE && !isPair()) {
            slideTo(x);
            return;
        }
        picked = m == null ? null : m.id;
        repaint();
        listener.picked(picked);
    }

    private void slideTo(int x) {
        int[] s = seen(true);
        at = Math.max(0, Math.min(1, (x - s[0]) / (float) Math.max(1, s[2])));
        repaint();
    }

    @Override
    protected void hoverAt(int x, int y) {
        pointX = x;
        pointY = y;
        if (ended != null && Math.max(Math.abs(x - ended[0]), Math.abs(y - ended[1])) > Theme.px(4)) {
            ended = null;
        }
        Grip over = gripAt(x, y);
        if (over == Grip.BAR || over == Grip.LINE && Math.abs(x - lineX()) <= handle()) {
            setHoverTarget(over, E_RESIZE_CURSOR);
            repaint();
            return;
        }
        if (over == Grip.GUIDE) {
            LayoutTools.Guide one = guideAt(x, y);
            boolean across = one == null ? rulerAt(x, y) == 0 : one.across;
            setHoverTarget(one == null || ended != null ? over : one, across ? N_RESIZE_CURSOR : E_RESIZE_CURSOR);
            repaint();
            return;
        }
        if (over == Grip.RULE) {
            Part p = ended == null ? partAt(x, y) : null;
            setHoverTarget(p == null ? over : p, CROSSHAIR_CURSOR);
            repaint();
            return;
        }
        Mark m = ended == null ? markAt(x, y) : null;
        Object target = m != null || ended != null ? m : partAt(x, y);
        setHoverTarget(target, m == null ? DEFAULT_CURSOR : HAND_CURSOR);
        repaint();
    }

    @Override
    protected void hoverGone() {
        super.hoverGone();
        pointX = -1;
        repaint();
    }

    // ------------------------------------------------------------------ painting

    @Override
    protected void paintContent(Graphics g, int contentX, int contentY) {
        int x = getX();
        int y = getY();
        g.translate(x, y);
        g.setAntiAliased(true);
        if (DIFFERENCE.equals(mode)) {
            caption(g, "What differs", true);
            picture(g, diff, 255, true);
            tools(g, true);
        } else if (SLIDER.equals(mode)) {
            slider(g);
        } else if (OVERLAY.equals(mode)) {
            picture(g, before, 255, false);
            picture(g, after, (int) (255 * at), true);
            outlines(g, false);
            outlines(g, true);
            tools(g, true);
            fade(g);
        } else {
            for (int side = 0; side < 2; side++) {
                if (image(side == 1) != null) {
                    caption(g, side == 0 ? "Before" : "After", side == 1);
                    picture(g, image(side == 1), 255, side == 1);
                    outlines(g, side == 1);
                    tools(g, side == 1);
                }
            }
            if (isPair()) {
                int[] p = pane(true);
                handle(g, barX(), p[1], p[3], false);
            }
        }
        if (tools.isRulers()) {
            for (int side = 0; side < 2; side++) {
                if (image(side == 1) != null && (isPair() || side == 1 || image(true) == null)) {
                    rulers(g, side == 1);
                }
            }
        }
        if (held != null) {
            tools.paintPlace(g, getStyle().getFont(), held, pointX, pointY);
        }
        g.translate(-x, -y);
    }

    private void rulers(Graphics g, boolean ofAfter) {
        boolean on = isAfter(pointX, pointY);
        int[] at = pointX >= 0 && isIn(seen(on), pointX, pointY) ? inPicture(on, pointX, pointY) : null;
        Part p = measured();
        Part here = p == null || measuredAfter() == ofAfter ? p : other(p, !ofAfter);
        tools.paintRulers(g, getStyle().getFont(), frame(ofAfter), seen(ofAfter), scale(ofAfter), at,
                here == null ? null : here.box);
    }

    /// The component whose box is shown: the one clicked, or else the one pointed at.
    private Part measured() {
        return anchor != null ? anchor : pointedAt();
    }

    private boolean measuredAfter() {
        return anchor != null ? anchorAfter : isAfter(pointX, pointY);
    }

    private Part pointedAt() {
        Object over = getHoverTarget();
        return tools.isMeasuring() && over instanceof Part ? (Part) over : null;
    }

    /// The grid, the guides and what is measured, over one picture.
    private void tools(Graphics g, boolean ofAfter) {
        int[] f = frame(ofAfter);
        int[] s = seen(ofAfter);
        int[] clip = g.getClip();
        g.clipRect(s[0], s[1], s[2], s[3]);
        tools.paintLines(g, f, s, image(ofAfter).getWidth());
        g.setClip(clip);
        if (tools.isMeasuring()) {
            int[] p = pane(ofAfter);
            g.clipRect(p[0], p[1], p[2], p[3]);
            measures(g, f, scale(ofAfter), ofAfter);
            g.setClip(clip);
        }
    }

    private void measures(Graphics g, int[] f, float scale, boolean ofAfter) {
        Font font = getStyle().getFont();
        if (rule != null) {
            tools.paintRule(g, font, f, scale, rule);
            return;
        }
        Part first = measured();
        if (first == null) {
            return;
        }
        boolean side = measuredAfter();
        Part here = side == ofAfter ? first : other(first, side);
        Part there = side == ofAfter ? other(first, side) : first;
        if (here == null) {
            return;
        }
        tools.paintBox(g, f, scale, here);
        Part to = pointedAt();
        boolean both = anchor != null && to != null && to != anchor; // NOPMD CompareObjectsWithEquals - the same one
        if (anchor != null) {
            Image img = image(ofAfter);
            tools.paintEdges(g, font, f, scale, LayoutTools.inLine(here, ofAfter ? partsAfter : partsBefore,
                    img.getWidth(), img.getHeight()));
        }
        Part second = both ? on(to, isAfter(pointX, pointY), ofAfter) : here.around();
        if (second == null) {
            return;
        }
        if (both) {
            tools.paintBox(g, f, scale, second);
        }
        // What was around it before can have been another component: no distance to that is the one here.
        Part secondThere = there == null ? null : other(second, ofAfter);
        tools.paintSpans(g, font, f, scale, LayoutTools.between(here.box, second.box),
                !ofAfter || secondThere == null ? null : LayoutTools.between(there.box, secondThere.box));
    }

    /// `p`, which is of the side `from`, on the side `to`; or null.
    private Part on(Part p, boolean from, boolean to) {
        return from == to ? p : other(p, from);
    }

    @Override
    protected void paintOverlay(Graphics g, int x, int y) {
        Object target = getHoverTarget();
        if (pointX < 0 || isEditInProgress()) {
            return;
        }
        g.translate(x, y);
        if (target instanceof LayoutTools.Guide) {
            LayoutTools.Guide one = (LayoutTools.Guide) target;
            callout(g, "Guide", Theme.accent(), Arrays.asList(tools.length(one.at) + " from the "
                    + (one.across ? "top" : "left"), "Drag it to move it, and off the picture to remove it."));
        } else if (tools.isMeasuring() && target instanceof Part) {
            callout(g, "Measure", LayoutTools.MEASURE, measuresSay((Part) target));
        } else if (target instanceof Mark) {
            Mark m = (Mark) target;
            callout(g, m.kind.title, m.kind.color(), says(m, partAt(pointX, pointY)));
        } else if (target instanceof Part) {
            List<String> says = new ArrayList<String>();
            says.add(((Part) target).what);
            callout(g, "No change found", Theme.muted(), says);
        }
        g.translate(-x, -y);
    }

    /// What was measured, in words, for the component pointed at.
    List<String> measuresSay(Part p) {
        boolean ofAfter = isAfter(pointX, pointY);
        List<String> says = new ArrayList<String>();
        if (anchor != null && anchor != p) { // NOPMD CompareObjectsWithEquals - the very same component
            says.add("From " + anchor.what + ":");
            Part from = on(anchor, anchorAfter, ofAfter);
            for (LayoutTools.Span s : LayoutTools.between(from == null ? anchor.box : from.box, p.box)) {
                says.add(s.name + ": " + tools.length(s.size()));
            }
        }
        says.addAll(tools.says(p, other(p, ofAfter), ofAfter));
        if (anchor == p) { // NOPMD CompareObjectsWithEquals - the very same component
            Image img = image(ofAfter);
            says.addAll(LayoutTools.says(LayoutTools.inLine(p, ofAfter ? partsAfter : partsBefore, img.getWidth(),
                    img.getHeight())));
        }
        int[] at = inPicture(ofAfter, pointX, pointY);
        String color = color(ofAfter ? after : before, at);
        String was = color(ofAfter ? before : after, at);
        says.add("Pointer: " + at[0] + ", " + at[1] + (color == null ? "" : "   " + color)
                + (was == null || was.equals(color) ? "" : ofAfter ? ", before " + was : ", after " + was));
        return says;
    }

    /// The color of a picture at a place as a stylesheet writes it, or null outside of it.
    private static String color(Image img, int[] at) {
        if (img == null || at[0] < 0 || at[1] < 0 || at[0] >= img.getWidth() || at[1] >= img.getHeight()) {
            return null;
        }
        String hex = Integer.toHexString(img.getRGBCached()[at[1] * img.getWidth() + at[0]] & 0xffffff);
        return "#" + "000000".substring(hex.length()) + hex;
    }

    /// All there is to say at a point where `m` is the innermost change and `part` the innermost
    /// component, which can be one that is only inside of what changed.
    static List<String> says(Mark m, Part part) {
        List<String> says = new ArrayList<String>();
        if (part != null && !part.what.equals(m.says.get(0))) {
            says.add(part.what);
            says.add(m.kind == Kind.NEW || m.kind == Kind.REMOVED ? "It is part of this:"
                    : "No change of its own was found. It is inside of this:");
        }
        says.addAll(m.says);
        if (m.also != null) {
            says.add(m.also.kind.title + " as well:");
            says.addAll(m.also.says.subList(1, m.also.says.size()));
        }
        return says;
    }

    private void slider(Graphics g) {
        int[] s = seen(true);
        int line = lineX();
        int[] clip = g.getClip();
        g.clipRect(0, 0, line, getHeight());
        caption(g, "Before", false);
        picture(g, before, 255, false);
        outlines(g, false);
        tools(g, false);
        g.setClip(clip);
        g.clipRect(line, 0, getWidth() - line, getHeight());
        Font font = getStyle().getFont();
        g.setFont(font);
        g.setColor(Theme.muted());
        g.drawString("After", s[0] + s[2] - font.stringWidth("After"), captionY());
        picture(g, after, 255, true);
        outlines(g, true);
        tools(g, true);
        g.setClip(clip);
        handle(g, line, s[1], s[3], true);
    }

    /// Something to take hold of: a line with a grip that points both ways.
    private void handle(Graphics g, int x, int y, int height, boolean strong) {
        boolean held = grip == Grip.BAR || grip == Grip.LINE || getHoverTarget() == Grip.BAR // NOPMD - constants
                || getHoverTarget() == Grip.LINE; // NOPMD CompareObjectsWithEquals - constants
        g.setColor(strong || held ? Theme.accent() : Theme.line());
        int thick = Math.max(2, Theme.px(strong || held ? 0.4f : 0.25f));
        g.fillRect(x - thick / 2, y, thick, height);
        int w = Theme.px(3.2f);
        int h = Theme.px(6);
        int top = y + height / 2 - h / 2;
        g.setColor(strong || held ? Theme.accent() : Theme.muted());
        g.fillRoundRect(x - w / 2, top, w, h, w, w);
        g.setColor(0xffffff);
        int tip = Theme.px(0.9f);
        int off = Theme.px(0.35f);
        int mid = top + h / 2;
        g.fillTriangle(x - off - tip, mid, x - off, mid - tip, x - off, mid + tip);
        g.fillTriangle(x + off + tip, mid, x + off, mid - tip, x + off, mid + tip);
    }

    /// The track over the picture that says how much of each is seen.
    private void fade(Graphics g) {
        Font font = getStyle().getFont();
        int[] s = seen(true);
        int y = captionY();
        g.setFont(font);
        g.setColor(Theme.muted());
        g.drawString("Before", s[0], y);
        g.drawString("After", s[0] + s[2] - font.stringWidth("After"), y);
        int space = Theme.px(2);
        int from = s[0] + font.stringWidth("Before") + space;
        int width = s[2] - font.stringWidth("Before") - font.stringWidth("After") - 2 * space;
        if (width > 0) {
            int mid = y + font.getHeight() / 2;
            int thick = Math.max(2, Theme.px(0.4f));
            g.setColor(Theme.line());
            g.fillRect(from, mid - thick / 2, width, thick);
            int knob = Theme.px(2.6f);
            g.setColor(Theme.accent());
            g.fillArc(from + (int) (width * at) - knob / 2, mid - knob / 2, knob, knob, 0, 360);
        }
    }

    private void caption(Graphics g, String text, boolean ofAfter) {
        g.setFont(getStyle().getFont());
        g.setColor(Theme.muted());
        g.drawString(text, seen(ofAfter)[0], captionY());
    }

    private void picture(Graphics g, Image img, int alpha, boolean ofAfter) {
        int[] f = frame(ofAfter);
        int[] s = seen(ofAfter);
        int[] clip = g.getClip();
        g.clipRect(s[0], s[1], s[2], s[3]);
        int was = g.getAlpha();
        g.setAlpha(was * alpha / 255);
        g.drawImage(img, f[0], f[1], f[2], f[3]);
        g.setAlpha(was);
        g.setClip(clip);
        g.setColor(Theme.line());
        g.drawRect(s[0] - 1, s[1] - 1, s[2] + 1, s[3] + 1);
    }

    /// The kinds that are asked for, and whatever is picked or pointed at besides. Of what can be
    /// seen: a change further down a form that scrolls is below the picture.
    private void outlines(Graphics g, boolean ofAfter) {
        int[] s = seen(ofAfter);
        int[] clip = g.getClip();
        g.clipRect(s[0], s[1], s[2], s[3]);
        Mark on = null;
        Object over = getHoverTarget();
        int thin = Math.max(1, Theme.px(0.25f));
        for (Mark m : outlines()) {
            boolean with = m.id.equals(picked);
            if (with && !m.follows) {
                on = m;
            } else if (with || outlined.contains(m.kind)) {
                outline(g, m, ofAfter, thin, 0);
            }
        }
        // The one picked and the one pointed at are drawn over their neighbours, and thicker.
        if (over instanceof Mark) {
            outline(g, (Mark) over, ofAfter, 2 * thin, 40);
        }
        if (on != null) {
            outline(g, on, ofAfter, 3 * thin, 0);
        }
        g.setClip(clip);
    }

    private void outline(Graphics g, Mark m, boolean ofAfter, int thick, int tint) {
        int[] box = ofAfter ? m.after : m.before;
        if (box == null) {
            return;
        }
        // What has scrolled out of its container is not seen, and an outline of it is around something else.
        int[] clip = g.getClip();
        for (Part p = in(box, ofAfter); p != null; p = p.in) {
            int[] r = placed(p.box, ofAfter);
            g.clipRect(r[0] - thick, r[1] - thick, r[2] + 2 * thick, r[3] + 2 * thick);
        }
        outline(g, m, box, ofAfter, thick, tint);
        g.setClip(clip);
    }

    /// The container of the component in `box`, or null.
    private Part in(int[] box, boolean ofAfter) {
        for (Part p : ofAfter ? partsAfter : partsBefore) {
            if (Arrays.equals(p.box, box)) {
                return p.in;
            }
        }
        return null;
    }

    private void outline(Graphics g, Mark m, int[] box, boolean ofAfter, int thick, int tint) {
        int[] r = placed(box, ofAfter);
        int[] f = frame(ofAfter);
        g.setColor(m.kind.color());
        if (tint > 0) {
            int alpha = g.getAlpha();
            g.setAlpha(alpha * tint / 255);
            g.fillRect(r[0], r[1], r[2], r[3]);
            g.setAlpha(alpha);
        }
        // Around the component, and at the edge of the picture just inside that.
        int x = r[0] - thick < f[0] && r[0] >= f[0] ? f[0] : r[0] - thick;
        int y = r[1] - thick < f[1] && r[1] >= f[1] ? f[1] : r[1] - thick;
        int right = r[0] + r[2];
        int bottom = r[1] + r[3];
        right = right + thick > f[0] + f[2] && right <= f[0] + f[2] + 1 ? f[0] + f[2] : right + thick;
        bottom = bottom + thick > f[1] + f[3] && bottom <= f[1] + f[3] + 1 ? f[1] + f[3] : bottom + thick;
        g.drawRect(x, y, right - x, bottom - y, thick);
    }

    /// Explains what the pointer is over, beside it.
    private void callout(Graphics g, String title, int color, List<String> says) {
        Font font = getStyle().getFont();
        int most = Math.max(Theme.px(30), Math.min(Theme.px(75), getWidth() - Theme.px(8)));
        List<String> lines = new ArrayList<String>();
        for (String s : says) {
            wrap(s, font, most, lines);
        }
        int width = font.stringWidth(title) + Theme.px(3);
        for (String s : lines) {
            width = Math.max(width, font.stringWidth(s));
        }
        int pad = Theme.px(1.8f);
        int step = font.getHeight() + Theme.px(0.5f);
        int w = width + 2 * pad;
        int h = step * (lines.size() + 1) + 2 * pad;
        int off = Theme.px(4);
        int x = pointX + off + w > getWidth() ? Math.max(0, pointX - off / 2 - w) : pointX + off;
        boolean beside = x >= pointX || x + w <= pointX;
        int above = pointY - off / 2 - h;
        // Not over the line to what it is measured from.
        int y = anchor != null && placed(anchor.box, anchorAfter)[1] > pointY ? above : pointY + off;
        if (y + h > getHeight()) {
            y = beside ? getHeight() - h : above;
        }
        y = Math.max(0, y);
        int arc = Theme.px(1.5f);
        g.setAntiAliased(true);
        g.setColor(Theme.muted());
        g.fillRoundRect(x - 1, y - 1, w + 2, h + 2, arc, arc);
        g.setColor(Theme.panel());
        g.fillRoundRect(x, y, w, h, arc, arc);
        int dot = Theme.px(1.8f);
        g.setColor(color);
        g.fillRect(x + pad, y + pad + (font.getHeight() - dot) / 2, dot, dot);
        g.setFont(font);
        g.setColor(Theme.muted());
        g.drawString(title, x + pad + dot + Theme.px(1.2f), y + pad);
        g.setColor(Theme.text());
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(lines.get(i), x + pad, y + pad + step * (i + 1));
        }
    }

    private static void wrap(String text, Font font, int width, List<String> into) {
        String line = "";
        int from = 0;
        while (from < text.length()) {
            int space = text.indexOf(' ', from);
            int to = space < 0 ? text.length() : space;
            String word = text.substring(from, to);
            String longer = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && font.stringWidth(longer) > width) {
                into.add(line);
                longer = word;
            }
            line = longer;
            from = to + 1;
        }
        if (line.length() > 0) {
            into.add(line);
        }
    }
}
