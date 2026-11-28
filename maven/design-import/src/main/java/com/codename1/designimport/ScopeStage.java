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
import com.codename1.art.RasterNode;
import com.codename1.art.ShapeNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Stage 1: decides which layer of the design is the screen.
///
/// A design file is rarely one screen. It has pages of frames, a phone and a tablet version
/// side by side, or a screen pasted into a picture of a device. This stage lists the frames
/// that look like screens, guesses each one's form factor from its size, pairs a phone frame
/// with a tablet frame of the same name, and, inside a chosen frame, steps past a device skin
/// to the screen it frames.
public final class ScopeStage {
    static final String STAGE = "scope";

    /// A layer that may be a screen.
    public static final class Frame {
        public String id;
        public String name;
        public String path;
        public double x;
        public double y;
        public double w;
        public double h;
        public ImportSession.Kind kind;
        public double scale;
        double score;
        ArtNode node;

        /// The frame as JSON-ready values.
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", id);
            m.put("name", name);
            m.put("path", path);
            m.put("bounds", bounds());
            m.put("kind", Text.lower(kind.name()));
            m.put("scale", Double.valueOf(scale));
            return m;
        }

        private List<Object> bounds() {
            List<Object> l = new ArrayList<Object>();
            l.add(Double.valueOf(x));
            l.add(Double.valueOf(y));
            l.add(Double.valueOf(w));
            l.add(Double.valueOf(h));
            return l;
        }
    }

    private ScopeStage() {
    }

    /// Lists the layers that may be screens, the most screen-like first.
    public static List<Frame> candidates(ArtDocument doc) {
        List<Frame> out = new ArrayList<Frame>();
        collect(doc.getRoot(), doc.getRoot().getTransform(), "", 0, out, doc);
        if (out.isEmpty()) {
            Frame f = frameFor(doc.getRoot(), doc.getRoot().getTransform(), "");
            if (f == null) {
                f = new Frame();
                f.id = doc.getRoot().getId();
                f.name = doc.getTitle();
                f.path = "";
                f.w = doc.getWidth();
                f.h = doc.getHeight();
                classify(f);
            }
            out.add(f);
        }
        for (int i = 0; i < out.size(); i++) {
            Frame f = out.get(i);
            if (f.id == null && f.node != null) {
                // SVG and hand-built documents carry no layer ids; a child-index path names the
                // frame exactly, where a name path would not ("Login / Phone" has a slash).
                f.id = indexPath(doc.getRoot(), f.node);
            }
        }
        // Highest score first; a stable insertion sort keeps document order for ties.
        for (int i = 1; i < out.size(); i++) {
            Frame k = out.get(i);
            int j = i - 1;
            while (j >= 0 && out.get(j).score < k.score) {
                out.set(j + 1, out.get(j));
                j--;
            }
            out.set(j + 1, k);
        }
        return out;
    }

    private static void collect(GroupNode g, Matrix m, String path, int depth, List<Frame> out, ArtDocument doc) {
        if (depth > 3) {
            return;
        }
        List<ArtNode> ch = g.getChildren();
        for (int i = 0; i < ch.size(); i++) {
            ArtNode n = ch.get(i);
            if (!(n instanceof GroupNode) || !n.isVisible()) {
                continue;
            }
            Matrix cm = m.multiply(n.getTransform());
            String p = path.length() == 0 ? safe(n.getName()) : path + "/" + safe(n.getName());
            Frame f = frameFor((GroupNode) n, cm, p);
            if (f != null && f.w >= 160 && f.h >= 160 && !holdsFrames((GroupNode) n)) {
                out.add(f);
            } else {
                // A page or a section: look inside for the frames.
                collect((GroupNode) n, cm, p, depth + 1, out, doc);
            }
        }
    }

    /// A page or canvas, or anything holding artboards or frames: the screens are inside it.
    static boolean holdsFrames(GroupNode g) {
        String st = g.getAttribute("sourceType");
        if ("page".equals(st) || "CANVAS".equals(st) || "DOCUMENT".equals(st)) {
            return true;
        }
        if ("FRAME".equals(st) || "artboard".equals(st) || "COMPONENT".equals(st) || "symbolMaster".equals(st)) {
            // A screen itself; frames nested in it are its cards and sections.
            return false;
        }
        List<ArtNode> ch = g.getChildren();
        for (int i = 0; i < ch.size(); i++) {
            ArtNode c = ch.get(i);
            if (c instanceof GroupNode && c.isVisible()) {
                String cst = c.getAttribute("sourceType");
                if ("artboard".equals(cst) || "FRAME".equals(cst) || "symbolMaster".equals(cst)) {
                    return true;
                }
            }
        }
        return layoutOfScreens(g);
    }

    /// A format with no artboards (SVG) still lays several screens out side by side, under one
    /// wrapper group: the `<svg>` element itself, or a group a tool put everything in. Such a
    /// wrapper draws nothing of its own, and every visible child is a screen-shaped group of
    /// frame size that overlaps none of the others. A screen with two columns fails this: it
    /// has a background, a header or text beside them.
    static boolean layoutOfScreens(GroupNode g) {
        List<ArtNode> ch = g.getChildren();
        List<Frame> fs = new ArrayList<Frame>();
        for (int i = 0; i < ch.size(); i++) {
            ArtNode c = ch.get(i);
            if (!c.isVisible()) {
                continue;
            }
            if (!(c instanceof GroupNode)) {
                return false;
            }
            Frame f = frameFor((GroupNode) c, c.getTransform(), "");
            if (f == null || f.w < 160 || f.h < 160 || f.score < 2) {
                return false;
            }
            for (int j = 0; j < fs.size(); j++) {
                Frame o = fs.get(j);
                if (f.x < o.x + o.w && o.x < f.x + f.w && f.y < o.y + o.h && o.y < f.y + f.h) {
                    return false;
                }
            }
            fs.add(f);
        }
        return fs.size() >= 2;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    static Frame frameFor(GroupNode g, Matrix m, String path) {
        double[] b = localBox(g);
        if (b == null) {
            return null;
        }
        Frame f = new Frame();
        f.id = g.getId();
        f.node = g;
        f.name = g.getName() == null ? "Screen" : g.getName();
        f.path = path;
        f.x = m.mapX(b[0], b[1]);
        f.y = m.mapY(b[0], b[1]);
        f.w = b[2] * Math.abs(m.getA());
        f.h = b[3] * Math.abs(m.getD());
        classify(f);
        // Something designed as a frame (Figma FRAME, Sketch artboard) is a stronger hint
        // than a group that happens to be big.
        String st = g.getAttribute("sourceType");
        if ("FRAME".equals(st) || "artboard".equals(st) || "COMPONENT".equals(st) || g.getFrame() != null) {
            f.score += 2;
        }
        if (st != null && "GROUP".equals(st)) {
            f.score -= 1;
        }
        return f;
    }

    /// A group's box: its frame when it has one, otherwise the union of what it draws.
    static double[] localBox(GroupNode g) {
        double[] fr = g.getFrame();
        if (fr != null) {
            return fr;
        }
        return g.getLocalBounds();
    }

    /// Guesses the form factor and the design scale from the frame's size.
    static void classify(Frame f) {
        if (byName(f)) {
            return;
        }
        double aspect = f.w / Math.max(1, f.h);
        if (aspect < 0.62 && isDesktopWidth(f.w)) {
            // A long web page is as narrow as a phone for its height; its width says desktop.
            f.kind = ImportSession.Kind.DESKTOP;
            f.scale = 1;
            f.score = 2;
            return;
        }
        double portraitWidth = Math.min(f.w, f.h);
        // Phones are narrower than 0.62 (9:19.5 is 0.46, the old 16:9 0.56); tablets are not
        // (iPad mini 0.66, iPad 0.69, 4:3 0.75).
        if (aspect < 0.62) {
            f.kind = ImportSession.Kind.PHONE;
            f.scale = snapScale(f.w / 390);
            f.score = 3;
        } else if (aspect < 0.85 || (aspect > 1.2 && aspect < 1.5 && portraitWidth / snapScale(portraitWidth / 800) < 1100)) {
            f.kind = ImportSession.Kind.TABLET;
            f.scale = snapScale(portraitWidth / 800);
            f.score = 2.5;
        } else if (aspect >= 1.5) {
            f.kind = ImportSession.Kind.DESKTOP;
            f.scale = f.w > 2600 ? 2 : 1;
            f.score = 2;
        } else {
            // Square-ish: a component or a dialog more than a screen.
            f.kind = ImportSession.Kind.PHONE;
            f.scale = snapScale(f.w / 390);
            f.score = 0.5;
        }
    }

    /// The widths desktop and web frames are drawn at, by the presets of Figma and Sketch.
    /// A phone drawn at 3x can be as wide (1125, 1170, 1242, 1284), and none of those is here.
    private static final int[] DESKTOP_WIDTHS = {1280, 1366, 1440, 1536, 1600, 1680, 1728, 1920, 2560};

    static boolean isDesktopWidth(double w) {
        for (int i = 0; i < DESKTOP_WIDTHS.length; i++) {
            if (Math.abs(w - DESKTOP_WIDTHS[i]) < 1) {
                return true;
            }
        }
        return false;
    }

    /// A frame named for its form factor ("Home / Desktop", "Checkout - iPad") is taken at its word.
    private static boolean byName(Frame f) {
        String n = f.name == null ? "" : Text.lower(f.name);
        String[] desk = {"desktop", "web", "macbook", "laptop", "browser"};
        String[] tab = {"tablet", "ipad"};
        String[] phone = {"phone", "mobile", "iphone", "android"};
        if (Text.hasWord(n, desk)) {
            f.kind = ImportSession.Kind.DESKTOP;
            f.scale = f.w > 2600 ? 2 : 1;
            f.score = 2.5;
            return true;
        }
        if (Text.hasWord(n, tab)) {
            f.kind = ImportSession.Kind.TABLET;
            f.scale = snapScale(Math.min(f.w, f.h) / 800);
            f.score = 2.5;
            return true;
        }
        if (Text.hasWord(n, phone)) {
            f.kind = ImportSession.Kind.PHONE;
            f.scale = snapScale(f.w / 390);
            f.score = 3;
            return true;
        }
        return false;
    }

    static double snapScale(double s) {
        double[] steps = {1, 1.5, 2, 3, 4};
        double best = 1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < steps.length; i++) {
            double d = Math.abs(steps[i] - s);
            if (d < bestD) {
                bestD = d;
                best = steps[i];
            }
        }
        return best;
    }

    /// Picks the scope when the session has none: links a phone and a tablet frame that share
    /// a name, otherwise takes the most screen-like frame.
    static void autoScope(ImportSession s) {
        if (!s.variants.isEmpty()) {
            return;
        }
        List<Frame> c = candidates(s.getDocument());
        if (s.designScale > 0) {
            // A known scale settles what the aspect only guesses: the width in dp.
            for (int i = 0; i < c.size(); i++) {
                Frame f = c.get(i);
                f.scale = s.designScale;
                if (f.kind != ImportSession.Kind.DESKTOP) {
                    f.kind = Math.min(f.w, f.h) / s.designScale >= 600 ? ImportSession.Kind.TABLET : ImportSession.Kind.PHONE;
                }
            }
        }
        Frame best = c.get(0);
        Frame partner = null;
        String stem = stem(best.name);
        for (int i = 1; i < c.size(); i++) {
            Frame o = c.get(i);
            if (o.kind != best.kind && stem.length() > 0 && stem.equals(stem(o.name))) {
                partner = o;
                break;
            }
        }
        s.variants.add(new ImportSession.Variant(best.id, best.kind));
        if (partner != null) {
            s.variants.add(new ImportSession.Variant(partner.id, partner.kind));
            s.issue(STAGE, Issue.Severity.INFO, null, "variants-linked",
                    "Linked \"" + best.name + "\" (" + Text.lower(best.kind.name()) + ") with \"" + partner.name
                    + "\" (" + Text.lower(partner.kind.name()) + ") as variants of one form.",
                    "Unlink with designimport_scope if they are different screens.");
        } else if (c.size() > 1) {
            s.issue(STAGE, Issue.Severity.INFO, null, "scope-auto",
                    "Imported \"" + best.name + "\", the most screen-like of " + c.size()
                    + " frames. Others: " + names(c, 1, 6) + ".",
                    "Pick another with designimport_scope.");
        }
    }

    private static String names(List<Frame> c, int from, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < c.size() && i < from + max; i++) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append('"').append(c.get(i).name).append('"');
        }
        if (c.size() > from + max) {
            sb.append(", ...");
        }
        return sb.toString();
    }

    /// A frame's name without its form factor words: "Home - Tablet" and "Home / phone"
    /// both become "home".
    static String stem(String name) {
        String n = Text.lower(name == null ? "" : name);
        String[] words = {"iphone", "ipad", "android", "phone", "tablet", "mobile", "desktop", "portrait",
            "landscape", "small", "large", "compact", "expanded", "regular"};
        for (int i = 0; i < words.length; i++) {
            int at = n.indexOf(words[i]);
            if (at >= 0) {
                n = n.substring(0, at) + n.substring(at + words[i].length());
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Text.isAlnum(c)) {
                sb.append(c);
            }
        }
        // Trailing digits are sizes ("Home 390", "Home 1024"), not part of the name.
        int end = sb.length();
        while (end > 0 && sb.charAt(end - 1) >= '0' && sb.charAt(end - 1) <= '9') {
            end--;
        }
        return sb.substring(0, end);
    }

    /// `#0/2/1`: the child indices leading from the root to `target`, or null.
    static String indexPath(GroupNode root, ArtNode target) {
        if (root == target) { // NOPMD CompareObjectsWithEquals - identity
            return "#";
        }
        List<ArtNode> ch = root.getChildren();
        for (int i = 0; i < ch.size(); i++) {
            ArtNode c = ch.get(i);
            if (c == target) { // NOPMD CompareObjectsWithEquals - identity
                return "#" + i;
            }
            if (c instanceof GroupNode) {
                String sub = indexPath((GroupNode) c, target);
                if (sub != null) {
                    return "#" + i + "/" + sub.substring(1);
                }
            }
        }
        return null;
    }

    /// Finds the node a scope id, index path (`#0/2`) or name path names.
    static ArtNode resolve(ArtDocument doc, String scope) {
        if (scope == null) {
            return doc.getRoot();
        }
        if (scope.startsWith("#")) {
            ArtNode cur = doc.getRoot();
            String rest = scope.substring(1);
            while (rest.length() > 0) {
                int slash = rest.indexOf('/');
                String part = slash < 0 ? rest : rest.substring(0, slash);
                rest = slash < 0 ? "" : rest.substring(slash + 1);
                int i;
                try {
                    i = Integer.parseInt(part);
                } catch (NumberFormatException ex) {
                    return null;
                }
                if (!(cur instanceof GroupNode) || i < 0 || i >= ((GroupNode) cur).getChildren().size()) {
                    return null;
                }
                cur = ((GroupNode) cur).getChildren().get(i);
            }
            return cur;
        }
        ArtNode n = doc.findById(scope);
        if (n != null) {
            return n;
        }
        // A name path: "Page 1/Login/Card".
        ArtNode cur = doc.getRoot();
        String rest = scope;
        while (rest.length() > 0 && cur instanceof GroupNode) {
            int slash = rest.indexOf('/');
            String part = slash < 0 ? rest : rest.substring(0, slash);
            rest = slash < 0 ? "" : rest.substring(slash + 1);
            ArtNode next = null;
            List<ArtNode> ch = ((GroupNode) cur).getChildren();
            for (int i = 0; i < ch.size(); i++) {
                if (part.equals(ch.get(i).getName())) {
                    next = ch.get(i);
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            cur = next;
        }
        return cur;
    }

    /// Steps past a device skin: when the scope's lowest layer is a picture (or a shape)
    /// covering the whole scope and one group inside it is clearly the screen, the screen
    /// becomes the scope. Returns the node to import.
    static ArtNode skipSkin(ImportSession s, ArtNode scope) {
        if (!(scope instanceof GroupNode)) {
            return scope;
        }
        GroupNode g = (GroupNode) scope;
        double[] sb = localBox(g);
        if (sb == null) {
            return scope;
        }
        GroupNode screen = null;
        boolean coveringPicture = false;
        List<ArtNode> ch = g.getChildren();
        for (int i = 0; i < ch.size(); i++) {
            ArtNode c = ch.get(i);
            String n = Text.lower(c.getName());
            if (Text.hasWord(n, new String[]{"screen", "content", "display", "viewport"}) && c instanceof GroupNode) {
                screen = (GroupNode) c;
            }
            double[] b = c.getBounds();
            if (b != null && (c instanceof RasterNode || c instanceof ShapeNode)
                    && b[2] >= sb[2] * 0.95 && b[3] >= sb[3] * 0.95
                    && Text.hasWord(n, new String[]{"skin", "device", "bezel", "frame", "iphone", "pixel", "mockup", "hardware"})) {
                coveringPicture = true;
            }
        }
        if (coveringPicture && screen != null) {
            s.issue(STAGE, Issue.Severity.INFO, null, "device-skin",
                    "\"" + TreeBuilder.label(scope) + "\" is a device skin; imported its screen \"" + TreeBuilder.label(screen) + "\".",
                    "Set the scope to the skin itself to import it whole.");
            return screen;
        }
        return scope;
    }
}
