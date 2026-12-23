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

package com.codename1.designimport;

import com.codename1.art.ArtDocument;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.ui.Image;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Works out what a tap on each element of a prototype opens.
///
/// The best source of a link wins, per element: the links file, the design's own prototype
/// (a Figma interaction, an anchor between HTML pages), then names -- a tab called after a
/// screen, a back arrow. A screen that still leads nowhere gets one guessed link, from its
/// main button to the next screen, so that whoever plays the prototype is never stuck.
final class PrototypeLinks {
    /// Where a link came from, best first.
    enum Source {
        FILE, DESIGN, NAME, GUESS
    }

    /// The target of a link that returns to the previous screen.
    static final String BACK = "back";

    /// One component of a generated form, and the design element it came from.
    static final class Element {
        final DNode node;
        final Element parent;
        final boolean leaf;
        /// The variant's corner in document space, to compare with the design's layers.
        final ImportSession.Variant variant;

        Element(DNode node, Element parent, boolean leaf, ImportSession.Variant variant) {
            this.node = node;
            this.parent = parent;
            this.leaf = leaf;
            this.variant = variant;
        }

        /// The component's name in the form.
        String tap() {
            return node.fieldName;
        }

        String text() {
            return node.role == DNode.Role.LABEL && node.text != null ? node.text : node.allText();
        }

        double area() {
            return node.w * node.h;
        }

        /// Fields, check boxes and switches are for using, not for leaving the screen.
        boolean input() {
            return node.role == DNode.Role.TEXT_FIELD || node.role == DNode.Role.CHECKBOX || node.role == DNode.Role.SWITCH;
        }

        boolean inside(DNode.Role role) {
            for (Element e = parent; e != null; e = e.parent) {
                if (e.node.role == role) {
                    return true;
                }
            }
            return false;
        }

        /// True for a tab, or a button that is one of the choices of a bar.
        boolean tab() {
            return parent != null && parent.node.role == DNode.Role.TABS;
        }
    }

    /// One tap on a screen: the component tapped and the screen it opens (null for back).
    static final class Link {
        final String tap;
        final Screen to;
        final Source source;

        Link(String tap, Screen to, Source source) {
            this.tap = tap;
            this.to = to;
            this.source = source;
        }

        String target() {
            return to == null ? BACK : to.name;
        }
    }

    /// One screen of the prototype: the form it became and what a tap on it does.
    static final class Screen {
        final String name;
        /// The form's fully qualified class name.
        final String className;
        /// The design's layers it was imported from, and what the import made of each.
        final List<ArtNode> frames = new ArrayList<ArtNode>();
        final List<ImportSession.Variant> variants = new ArrayList<ImportSession.Variant>();
        /// Every component of every arrangement, containers before what is in them.
        final List<Element> elements = new ArrayList<Element>();
        final Map<String, Image> images = new HashMap<String, Image>();
        final List<Link> links = new ArrayList<Link>();
        /// Components the links file says must not be linked.
        private final Set<String> unlinked = new HashSet<String>();
        /// A link of the whole frame, for the main button; its `tap` is unused.
        private Link frameLink;

        Screen(String name, String className) {
            this.name = name;
            this.className = className;
        }

        /// Reads the components of the session's variants, in the order the form adds them.
        void read(ImportSession s) {
            for (ImportSession.Variant v : s.variants) {
                ArtNode frame = ScopeStage.resolve(s.getDocument(), v.scopeId);
                if (frame != null) {
                    frames.add(frame);
                    variants.add(v);
                }
                if (v.root != null) {
                    collect(v.root, new Element(v.root, null, false, v), v);
                }
            }
            if (s.getCode() != null) {
                images.putAll(s.getCode().images);
            }
        }

        private void collect(DNode n, Element at, ImportSession.Variant v) {
            for (DNode c : n.children) {
                if (c.excluded || c.role == DNode.Role.SPACER) {
                    continue;
                }
                boolean leaf = FormWalker.isLeaf(c, n);
                Element e = new Element(c, at, leaf, v);
                if (c.fieldName != null) {
                    elements.add(e);
                }
                if (!leaf) {
                    collect(c, e, v);
                }
            }
        }

        Link link(String tap) {
            for (Link l : links) {
                if (l.tap.equals(tap)) {
                    return l;
                }
            }
            return null;
        }

        /// Adds a link unless a better source already decided this component.
        boolean add(String tap, Screen to, Source source) {
            if (tap == null || to == this || unlinked.contains(tap) || link(tap) != null) { // NOPMD CompareObjectsWithEquals - identity
                return false;
            }
            links.add(new Link(tap, to, source));
            return true;
        }

        boolean leadsOn() {
            for (Link l : links) {
                if (l.to != null) {
                    return true;
                }
            }
            return false;
        }

        boolean primary(Element e) {
            return !elements.isEmpty() && e.variant == elements.get(0).variant; // NOPMD CompareObjectsWithEquals - identity
        }

        double width(Element e) {
            return e.variant.width;
        }

        double height(Element e) {
            return e.variant.height;
        }
    }

    private final ArtDocument document;
    private final List<Screen> screens;
    /// What could not be done as asked, for the summary.
    final List<String> problems = new ArrayList<String>();
    private Screen start;

    PrototypeLinks(ArtDocument document, List<Screen> screens) {
        this.document = document;
        this.screens = screens;
        this.start = screens.get(0);
    }

    Screen start() {
        return start;
    }

    /// Links the screens. `file` is the parsed links file, or null.
    void run(Map<String, Object> file) {
        designStart();
        if (file != null) {
            fromFile(file);
        }
        for (Screen s : screens) {
            for (int f = 0; f < s.frames.size(); f++) {
                fromDesign(s, s.frames.get(f), f);
            }
            fromFrame(s);
            fromNames(s);
        }
        for (Screen s : screens) {
            if (!s.leadsOn() && screens.size() > 1) {
                Element e = mainButton(s, false);
                if (e == null) {
                    problems.add("\"" + s.name + "\" has nothing to tap, so the prototype cannot go on from it.");
                } else {
                    // Where the frame goes, when its main button only goes back, before a guess.
                    boolean drawn = s.frameLink != null && s.frameLink.to != null;
                    s.add(e.tap(), drawn ? s.frameLink.to : screens.get((screens.indexOf(s) + 1) % screens.size()),
                            drawn ? Source.DESIGN : Source.GUESS);
                }
            }
            sayFrameLeftOut(s);
        }
    }

    /// The screens no sequence of taps reaches from the start.
    List<Screen> unreachable() {
        List<Screen> seen = new ArrayList<Screen>();
        seen.add(start);
        for (int i = 0; i < seen.size(); i++) { // NOPMD ForLoopCanBeForeach - the list grows while it is walked
            List<Link> links = seen.get(i).links;
            for (Link l : links) {
                Screen to = l.to;
                if (to != null && !seen.contains(to)) {
                    seen.add(to);
                }
            }
        }
        List<Screen> out = new ArrayList<Screen>(screens);
        out.removeAll(seen);
        return out;
    }

    // ---- the links file ----

    private void fromFile(Map<String, Object> file) {
        Object first = file.get("start");
        if (first != null) {
            Screen s = screen(String.valueOf(first));
            if (s == null) {
                problems.add("The links file starts at \"" + first + "\", which is not a screen; the screens are " + names() + ".");
            } else {
                start = s;
            }
        }
        Object all = file.get("links");
        if (!(all instanceof List)) {
            return;
        }
        for (Object o : (List<?>) all) {
            if (!(o instanceof Map)) {
                problems.add("The links file has a link that is not {\"from\", \"tap\", \"to\"}: " + o);
                continue;
            }
            Map<?, ?> l = (Map<?, ?>) o;
            String what = l.get("from") + " / " + l.get("tap") + " -> " + l.get("to");
            Screen from = screen(String.valueOf(l.get("from")));
            String target = String.valueOf(l.get("to"));
            boolean none = "none".equals(norm(target)) && screen(target) == null;
            boolean back = BACK.equals(norm(target)) && screen(target) == null;
            Screen to = back || none ? null : screen(target);
            if (from == null || !back && !none && to == null) {
                problems.add("The links file's " + what + " names no such screen; the screens are " + names() + ".");
                continue;
            }
            Element e = named(from, String.valueOf(l.get("tap")));
            if (e == null) {
                problems.add("The links file's " + what + " names nothing on \"" + from.name + "\"; it has " + taps(from) + ".");
            } else if (e.input()) {
                problems.add("The links file's " + what + " is on a field, a check box or a switch, which keeps its own use;"
                        + " link a button, a label, a picture or a container.");
            } else if (none) {
                from.unlinked.add(e.tap());
            } else if (to == from) { // NOPMD CompareObjectsWithEquals - identity
                problems.add("The links file's " + what + " stays on the same screen.");
            } else if (!from.add(e.tap(), to, Source.FILE)) {
                problems.add("The links file's " + what + " links something the file already linked.");
            }
        }
    }

    /// The component the links file means: by its name in the form, else by what it says.
    private static Element named(Screen s, String tap) {
        for (Element e : s.elements) {
            if (tap.equals(e.tap())) {
                return e;
            }
        }
        String n = norm(tap);
        for (int i = 0; i < s.elements.size() && n.length() > 0; i++) {
            Element e = s.elements.get(i);
            if (n.equals(norm(e.text())) || n.equals(norm(e.node.name))) {
                return e;
            }
        }
        return null;
    }

    private static String taps(Screen s) {
        StringBuilder sb = new StringBuilder();
        for (Element e : s.elements) {
            if (!e.input() && s.primary(e)) {
                sb.append(sb.length() == 0 ? "" : ", ").append(e.tap());
            }
        }
        return sb.length() == 0 ? "nothing to tap" : sb.toString();
    }

    private String names() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < screens.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(screens.get(i).name);
        }
        return sb.toString();
    }

    /// The screen a name means, or null: as written first, then as [#norm(String)] reads it.
    private Screen screen(String name) {
        for (Screen s : screens) {
            if (s.name.equals(name)) {
                return s;
            }
        }
        String n = norm(name);
        for (Screen s : screens) {
            if (n.length() > 0 && n.equals(norm(s.name))) {
                return s;
            }
        }
        return null;
    }

    // ---- links the design has ----

    private void designStart() {
        List<ArtNode> pages = document.getRoot().getChildren();
        for (ArtNode n : pages) {
            String id = n.getAttribute("prototypeStart");
            Screen s = id == null ? null : screenOf(id);
            if (s != null) {
                start = s;
                return;
            }
        }
    }

    /// The screen a node of the design is, or is in.
    private Screen screenOf(String id) {
        ArtNode n = document.findById(id);
        while (n != null) {
            for (Screen s : screens) {
                if (s.frames.contains(n)) {
                    return s;
                }
            }
            n = document.parentOf(n);
        }
        return null;
    }

    private void fromDesign(Screen s, ArtNode n, int variant) {
        String target = n.isVisible() ? n.getAttribute("linkTarget") : null;
        if (target != null) {
            boolean back = BACK.equals(target);
            Screen to = back ? null : screenOf(target);
            if (back || to != null && to != s) { // NOPMD CompareObjectsWithEquals - identity
                if (s.frames.get(variant) == n) { // NOPMD CompareObjectsWithEquals - identity
                    // A phone's frame and a tablet's are one form, so one link for the two.
                    s.frameLink = s.frameLink == null ? new Link(null, to, Source.DESIGN) : s.frameLink;
                } else {
                    Element e = elementFor(s, n, variant);
                    if (e != null) {
                        s.add(e.tap(), to, Source.DESIGN);
                    }
                }
            } else if (to == null) {
                String line = "\"" + TreeBuilder.label(n) + "\" on \"" + s.name + "\" opens something that is not one of the screens.";
                if (!problems.contains(line)) {
                    problems.add(line);
                }
            }
        }
        if (n instanceof GroupNode && n.isVisible()) {
            List<ArtNode> ch = ((GroupNode) n).getChildren();
            for (ArtNode c : ch) {
                fromDesign(s, c, variant);
            }
        }
    }

    /// A link on the frame itself (tap anywhere, or go on after a delay) is given to the main
    /// button: a form has no component that is all of it. After the links of the frame's own
    /// layers, since the one drawn on the button is the button's.
    private static void fromFrame(Screen s) {
        Element e = s.frameLink == null ? null : mainButton(s, true);
        if (e != null) {
            s.add(e.tap(), s.frameLink.to, Source.DESIGN);
        }
    }

    /// Says so when nothing on the screen goes where its frame does.
    private void sayFrameLeftOut(Screen s) {
        if (s.frameLink == null) {
            return;
        }
        for (Link l : s.links) {
            if (l.to == s.frameLink.to || l.source == Source.FILE) { // NOPMD CompareObjectsWithEquals - identity
                return;
            }
        }
        problems.add("\"" + s.name + "\" also goes " + (s.frameLink.to == null ? "back" : "to \"" + s.frameLink.to.name + "\"")
                + " as a whole. That was left out: what is on it has links of its own.");
    }

    /// The component a layer became. The stages merge, split and drop layers (a hotspot that
    /// draws nothing has no component at all), so a layer without one of its own is found by
    /// where it is: the component that covers most nearly the same box, else the smallest one
    /// under the layer's middle, when it is not much more than the layer. Null when there is
    /// none, or when it is a field, which keeps its own use.
    private Element elementFor(Screen s, ArtNode layer, int variant) {
        Matrix m = document.toDocument(layer);
        double[] b = layer instanceof GroupNode ? ScopeStage.localBox((GroupNode) layer) : layer.getLocalBounds();
        Element best = null;
        double bestScore = 0.25;
        Element under = null;
        for (Element e : s.elements) {
            if (e.variant != s.variants.get(variant)) { // NOPMD CompareObjectsWithEquals - identity
                continue;
            }
            if (e.node.source == layer) { // NOPMD CompareObjectsWithEquals - identity
                return e.input() ? null : e;
            }
            if (m == null || b == null) {
                continue;
            }
            double x = m.mapX(b[0], b[1]) - e.variant.originX;
            double y = m.mapY(b[0], b[1]) - e.variant.originY;
            double w = b[2] * Math.abs(m.getA());
            double h = b[3] * Math.abs(m.getD());
            DNode n = e.node;
            double score = Fidelity.iou(n.x, n.y, n.w, n.h, x, y, w, h);
            if (score > bestScore) {
                bestScore = score;
                best = e;
            }
            double cx = x + w / 2;
            double cy = y + h / 2;
            if (cx >= n.x && cx <= n.right() && cy >= n.y && cy <= n.bottom() && (e.leaf || e.area() <= 4 * w * h)
                    && (under == null || e.area() <= under.area())) {
                under = e;
            }
        }
        Element found = best == null ? under : best;
        return found == null || found.input() ? null : found;
    }

    // ---- links by name ----

    private void fromNames(Screen s) {
        List<Element> linked = new ArrayList<Element>();
        for (Element e : s.elements) {
            if (e.input() || within(e, linked)) {
                continue;
            }
            Screen to = sameName(s, e);
            if (to != null) {
                Element row = row(e);
                s.add(row.tap(), to, Source.NAME);
                linked.add(row);
            } else if (goesBack(s, e)) {
                s.add(e.tap(), null, Source.NAME);
                linked.add(e);
            }
        }
    }

    private static boolean within(Element e, List<Element> linked) {
        for (Element p = e; p != null; p = p.parent) {
            if (linked.contains(p)) {
                return true;
            }
        }
        return false;
    }

    /// The other screen an element is called after, by what it says or by its layer's name.
    private Screen sameName(Screen s, Element e) {
        if (!e.leaf && e.area() > s.width(e) * s.height(e) * 0.4) {
            // The group everything is in, not something to tap.
            return null;
        }
        // A bar's title: the only words in its middle, whatever icon is beside them. Several there
        // are the places the bar goes to.
        Element middle = e.node.slot == null && e.parent != null ? e.parent : e;
        if (e.node.role != DNode.Role.BUTTON && "CENTER".equals(middle.node.slot) && middle.parent != null
                && middle.parent.node.role == DNode.Role.TOOLBAR && norm(middle.text()).equals(norm(e.text()))) {
            return null;
        }
        String text = norm(e.text());
        String name = withoutKind(e.node.name);
        for (Screen o : screens) {
            String n = norm(o.name);
            if (o != s && n.length() > 0 && (n.equals(text) || n.equals(name))) { // NOPMD CompareObjectsWithEquals - identity
                return o;
            }
        }
        return null;
    }

    /// The row or card a label is the heading of: people tap anywhere on it.
    private static Element row(Element e) {
        Element p = e.parent;
        for (int up = 0; up < 3 && p != null && e.node.role == DNode.Role.LABEL; up++) {
            if ((p.node.role == DNode.Role.LIST_ITEM || p.node.role == DNode.Role.CARD) && p.tap() != null
                    && p.text().startsWith(e.text().trim())) {
                return p;
            }
            p = p.parent;
        }
        return e;
    }

    private static final String[] BACK_TEXTS = {"back", "goback", "cancel", "close", "dismiss"};
    /// Arrows and crosses drawn as text: left arrows, single angle quotes, multiplication signs.
    private static final String BACK_GLYPHS = "<\u2190\u2039\u276e\u27f5\u2b05\u3008\u00d7\u2715\u2716";

    private static boolean goesBack(Screen s, Element e) {
        if (!e.leaf || e.tab() || e.area() > s.width(e) * s.height(e) * 0.15) {
            return false;
        }
        String raw = e.text().trim();
        String text = norm(raw);
        if (raw.length() > 0) {
            // The icon fonts write an arrow as its name.
            return in(BACK_TEXTS, text) || raw.length() == 1 && BACK_GLYPHS.indexOf(raw.charAt(0)) >= 0
                    || "arrowback".equals(text) || "arrowbackios".equals(text) || "chevronleft".equals(text);
        }
        List<String> words = words(e.node.name);
        if (words.contains("top")) {
            return false;
        }
        boolean left = words.contains("left") && (words.contains("arrow") || words.contains("chevron") || words.contains("caret"));
        if (left || words.contains("back") || words.contains("close") || words.contains("cancel")) {
            return true;
        }
        DNode n = e.node;
        double dp = s.width(e) / 390;
        boolean corner = n.x + n.w / 2 < s.width(e) * 0.2 && n.y < 140 * dp && n.w <= 56 * dp && n.h <= 56 * dp;
        return corner && pointsLeft(s.images.get(picture(n)));
    }

    private static String picture(DNode n) {
        for (int i = 0; n.imageName == null && i < n.children.size(); i++) {
            String p = picture(n.children.get(i));
            if (p != null) {
                return p;
            }
        }
        return n.imageName;
    }

    /// Whether an icon is a left chevron or arrow: its ink starts at one point half way up
    /// and spreads from there, and on the right it is either the two ends of the chevron or
    /// the arrow's shaft.
    static boolean pointsLeft(Image icon) {
        if (icon == null) {
            return false;
        }
        int w = icon.getWidth();
        int h = icon.getHeight();
        int[] px = icon.getRGB();
        int x0 = w;
        int x1 = -1;
        int y0 = h;
        int y1 = -1;
        for (int i = 0; i < px.length; i++) {
            if (px[i] >>> 24 > 127) {
                x0 = Math.min(x0, i % w);
                x1 = Math.max(x1, i % w);
                y0 = Math.min(y0, i / w);
                y1 = Math.max(y1, i / w);
            }
        }
        int iw = x1 - x0 + 1;
        int ih = y1 - y0 + 1;
        if (iw < 6 || ih < 6 || iw * ih > w * h * 0.95 && px[0] >>> 24 > 127) {
            return false;
        }
        double[] tip = ink(px, w, x0 + iw * 0.06, y0, ih);
        double[] mid = ink(px, w, x0 + iw * 0.3, y0, ih);
        double[] end = ink(px, w, x0 + iw * 0.92, y0, ih);
        boolean point = tip[1] - tip[0] <= 0.45 && Math.abs(tip[0] + tip[1] - 1) <= 0.2;
        boolean opens = mid[1] - mid[0] >= tip[1] - tip[0] + 0.12 && Math.abs(mid[0] + mid[1] - 1) <= 0.2;
        boolean chevron = end[1] - end[0] >= 0.75 && end[2] < 0.6;
        boolean shaft = end[1] - end[0] <= 0.35 && Math.abs(end[0] + end[1] - 1) <= 0.2;
        return point && opens && (chevron || shaft);
    }

    /// The first and last inked row of a column, and how much of it is inked, as fractions of
    /// the ink's height.
    private static double[] ink(int[] px, int w, double column, int y0, int ih) {
        int first = -1;
        int last = -1;
        int count = 0;
        for (int y = 0; y < ih; y++) {
            if (px[(y0 + y) * w + (int) column] >>> 24 > 127) {
                first = first < 0 ? y : first;
                last = y;
                count++;
            }
        }
        return first < 0 ? new double[]{0, 1, 1} : new double[]{first / (double) ih, (last + 1) / (double) ih, count / (double) ih};
    }

    // ---- the guess ----

    /// What a person would tap to go on: the largest filled button, else any button, else the
    /// first card or row, else whatever is largest. Null when the screen has nothing. One that
    /// has a link is passed over unless `linked`.
    private static Element mainButton(Screen s, boolean linked) {
        Element best = null;
        double bestRank = 0;
        for (Element e : s.elements) {
            if (e.input() || !s.primary(e) || e.tap() == null || s.unlinked.contains(e.tap())
                    || !linked && s.link(e.tap()) != null) {
                continue;
            }
            double size = e.area() / Math.max(1, s.width(e) * s.height(e));
            DNode n = e.node;
            double rank;
            if (n.role == DNode.Role.BUTTON && !e.tab()) {
                rank = filled(e) ? 6 : 5;
            } else if (n.role == DNode.Role.CARD || n.role == DNode.Role.LIST_ITEM) {
                rank = 4;
                size = 0;
            } else if (e.leaf && !e.tab() && !e.inside(DNode.Role.TOOLBAR) && n.role != DNode.Role.DIVIDER) {
                rank = 3;
            } else if (e.leaf) {
                rank = 2;
            } else {
                rank = 1;
            }
            rank += Math.min(0.99, size);
            if (rank > bestRank) {
                bestRank = rank;
                best = e;
            }
        }
        return best;
    }

    /// Whether a button stands out from what it is on.
    private static boolean filled(Element e) {
        if (e.node.imageBackground || e.node.gradientTo != null) {
            return true;
        }
        if (e.node.background == null || e.node.backgroundAlpha < 0.3) {
            return false;
        }
        for (Element p = e.parent; p != null; p = p.parent) {
            if (p.node.background != null && p.node.backgroundAlpha > 0.5) {
                return !p.node.background.equals(e.node.background);
            }
        }
        return (e.node.background.intValue() & 0xffffff) != 0xffffff;
    }

    // ---- names ----

    private static boolean in(String[] all, String s) {
        for (String a : all) {
            if (a.equals(s)) {
                return true;
            }
        }
        return false;
    }

    /// A name as links compare it: letters and digits only, in lower case, without a trailing
    /// "screen" or "page".
    static String norm(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; s != null && i < s.length(); i++) {
            if (Character.isLetterOrDigit(s.charAt(i))) {
                // One character at a time, which does not depend on the machine's language.
                sb.append(Character.toLowerCase(s.charAt(i)));
            }
        }
        String n = sb.toString();
        for (String tail : new String[]{"screen", "page"}) {
            if (n.length() > tail.length() && n.endsWith(tail)) {
                return n.substring(0, n.length() - tail.length());
            }
        }
        return n;
    }

    /// A layer's name without what kind of control it is: "Tab / Home" and "home icon" are
    /// both "home".
    private static String withoutKind(String name) {
        String[] kinds = {"button", "btn", "tab", "link", "icon", "ic", "item", "nav", "menu"};
        List<String> words = words(name);
        while (words.size() > 1 && in(kinds, words.get(words.size() - 1))) {
            words.remove(words.size() - 1);
        }
        while (words.size() > 1 && in(kinds, words.get(0))) {
            words.remove(0);
        }
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            sb.append(word);
        }
        return norm(sb.toString());
    }

    /// The lower cased words of a layer's name, split at punctuation and at capitals.
    static List<String> words(String name) {
        List<String> out = new ArrayList<String>();
        StringBuilder word = new StringBuilder();
        for (int i = 0; name != null && i <= name.length(); i++) {
            char c = i < name.length() ? name.charAt(i) : ' ';
            boolean part = Character.isLetterOrDigit(c);
            if (word.length() > 0 && (!part || Character.isUpperCase(c) && !Character.isUpperCase(name.charAt(i - 1)))) {
                out.add(word.toString());
                word.setLength(0);
            }
            if (part) {
                word.append(Character.toLowerCase(c));
            }
        }
        return out;
    }
}
