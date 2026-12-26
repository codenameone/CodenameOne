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
package com.codename1.presentation;

import com.codename1.impl.office.ClipSource;
import com.codename1.impl.office.ZipParts;
import com.codename1.impl.xml.XmlScanner;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.Table;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Reads a PowerPoint 2007 or later `.pptx` (Office Open XML PresentationML).
///
/// Masters and layouts have no place in the model, so everything a slide takes from them --
/// placeholder positions, text styles, background, the art drawn behind the slide -- is
/// resolved into the slide itself. Anything that cannot be converted is left out with a
/// warning on the presentation; a damaged shape loses that shape, never the file.
final class PptxReader {
    private static final String KIND = "PowerPoint presentation";
    private static final int MAX_SLIDES = 5000;
    private static final int MAX_RELS = 10000;
    private static final int MAX_GROUP_DEPTH = 32;
    private static final int MAX_WARNINGS = 200;
    private static final int MAX_SHAPES = 20000;
    private static final double EMU = 1 / 12700.0;

    /// One XML part with its relationships.
    static final class Part {
        final String name;
        final PptxNode root;
        final Map<String, String> targets = new HashMap<String, String>();
        final Map<String, String> externals = new HashMap<String, String>();
        final Map<String, String> types = new HashMap<String, String>();
        final List<String> order = new ArrayList<String>();

        Part(String name, PptxNode root) {
            this.name = name;
            this.root = root;
        }

        /// The part a relationship points at inside the package, or null.
        String target(String id) {
            return targets.get(id);
        }

        /// The target of an external relationship (a hyperlink), or null.
        String external(String id) {
            return externals.get(id);
        }

        /// The first internal target of a relationship type ending with `suffix`.
        String byType(String suffix) {
            for (String id : order) {
                String t = types.get(id);
                if (t != null && t.endsWith(suffix) && targets.get(id) != null) {
                    return targets.get(id);
                }
            }
            return null;
        }
    }

    /// What a slide's shapes are read against.
    private static final class Context {
        // the ids of the slide's narration sound shapes, which are the recording's, not shapes
        Set<String> narration;
        // for a narration PowerPoint itself recorded: each narration shape's start, by id
        Map<String, Long> recorded;
        String slidePath;
        Part part;
        Part layout;
        Part master;
        boolean inherited;
        final Set<String> used = new HashSet<String>();
        final Map<String, String> spids = new HashMap<String, String>();
        int shapes;
    }

    private final Map<String, byte[]> parts;
    // the movies and sounds left in the file by a read from a path, by entry name
    private final Map<String, ClipSource> media = new HashMap<String, ClipSource>();
    // one picture per clip entry, so a clip several slides play is written once again
    private final Map<String, Picture> streamed = new HashMap<String, Picture>();
    private final long[] budget = {XmlScanner.MAX_DOCUMENT};
    private final Map<String, Part> cache = new HashMap<String, Part>();
    private final Set<String> warnings = new LinkedHashSet<String>();
    private final List<String> raw = new ArrayList<String>();
    /// The id each listed slide part is read under, for links that jump to a slide.
    final Map<String, String> slideIds = new HashMap<String, String>();
    Theme theme = Theme.DEFAULT;
    private long seq;
    private long maxNumber;
    private float slideWidth = 960;
    private float slideHeight = 540;

    private PptxReader(Map<String, byte[]> parts) {
        this.parts = parts;
    }

    // a reader over no package, for a chart part read on its own (a Word document's chart)
    static PptxReader detached() {
        return new PptxReader(new HashMap<String, byte[]>());
    }

    static Presentation read(InputStream in) throws IOException {
        return new PptxReader(ZipParts.read(in, KIND)).run();
    }

    // movies are stored as they are, so a package of them is as large as the movies; the zip
    // budget still grows only with the package, at the ratio no bomb stays under
    private static final long PACKAGE_CEILING = 3L * 1024 * 1024 * 1024 + 512L * 1024 * 1024;

    /// Reads a package file, leaving its movies and sounds in the file: each is a streamed
    /// picture read when it is played or saved.
    static Presentation read(String path) throws IOException {
        Map<String, ClipSource> media = new HashMap<String, ClipSource>();
        PptxReader r = new PptxReader(ZipParts.readFile(path, KIND, ZipParts.MAX_TOTAL, PACKAGE_CEILING, media));
        r.media.putAll(media);
        return r.run();
    }

    /// Reads a password protected package file, leaving its movies and sounds in the
    /// encrypted file: each is decrypted when it is played or saved.
    static Presentation read(com.codename1.impl.office.EncryptedPackageFile pkg) throws IOException {
        Map<String, ClipSource> media = new HashMap<String, ClipSource>();
        PptxReader r = new PptxReader(ZipParts.readFile(pkg, KIND, ZipParts.MAX_TOTAL, PACKAGE_CEILING, media));
        r.media.putAll(media);
        return r.run();
    }

    void warn(String s) {
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(s);
        }
    }

    // the layouts the slides use, by part name, in the order first met
    // the first slide master a layout was read under, or null
    private Slide masterRead;
    private final Map<String, Slide> layoutsRead = new java.util.LinkedHashMap<String, Slide>();

    String nextId(char prefix) {
        seq++;
        return String.valueOf(prefix) + seq;
    }

    byte[] data(String name) {
        return parts.get(name);
    }

    // whether the file holds the narration table, whose sound shapes are then not slide clips
    private boolean keepNarration;
    // a narration PowerPoint recorded, by slide id: each slide's sounds as {clip, delay}
    private final Map<String, List<Object[]>> recordedNarration = new HashMap<String, List<Object[]>>();

    private Presentation run() throws IOException {
        Part pkg = rels(new Part("", null));
        String main = pkg.byType("/officeDocument");
        if (main == null) {
            main = "ppt/presentation.xml";
        }
        Part pres = part(main);
        if (pres == null || !"presentation".equals(pres.root.name)) {
            throw new IOException("Not a " + KIND + ": it has no presentation part");
        }
        PptxNode size = pres.root.child("sldSz");
        if (size != null) {
            float w = PptxDrawing.pt(size.num("cx", 12192000));
            float h = PptxDrawing.pt(size.num("cy", 6858000));
            if (w > 0 && h > 0 && w <= 100000 && h <= 100000) {
                slideWidth = w;
                slideHeight = h;
            } else {
                warn("A slide size out of range was replaced by 16:9");
            }
        }
        String themePath = pres.byType("/theme");
        List<String> slidePaths = new ArrayList<String>();
        PptxNode list = pres.root.child("sldIdLst");
        if (list != null) {
            List<PptxNode> ids = list.all("sldId");
            for (PptxNode item : ids) {
                if (slidePaths.size() >= MAX_SLIDES) {
                    warn("Slides past " + MAX_SLIDES + " were left out");
                    break;
                }
                String t = pres.target(item.attr("r:id"));
                if (t == null) {
                    warn("A slide the presentation lists is missing");
                } else {
                    slidePaths.add(t);
                    // the id is the slide's place in the presentation's own list, fixed
                    // before any slide is read: a damaged slide left out below must not
                    // move a later slide onto an id a jump link names for another one
                    if (!slideIds.containsKey(t)) {
                        slideIds.put(t, "s" + slidePaths.size());
                    }
                }
            }
        }
        if (themePath == null && !slidePaths.isEmpty()) {
            Part s = part(slidePaths.get(0));
            Part l = s == null ? null : related(s, "/slideLayout");
            Part m = l == null ? null : related(l, "/slideMaster");
            themePath = m == null ? null : m.byType("/theme");
        }
        Part th = themePath == null ? null : part(themePath);
        if (th != null) {
            theme = theme(th.root);
            byte[] raw = parts.get(themePath);
            if (raw != null && !parts.containsKey(themePath.substring(0, themePath.lastIndexOf('/') + 1) + "_rels/"
                    + themePath.substring(themePath.lastIndexOf('/') + 1) + ".rels")) {
                theme = theme.withSource(new String(raw, "UTF-8"));
            }
        }
        String title = null;
        String corePath = pkg.byType("/core-properties");
        Part core = part(corePath == null ? "docProps/core.xml" : corePath);
        if (core != null && core.root.child("title") != null) {
            String t = core.root.child("title").text().trim();
            title = t.length() == 0 ? null : t;
        }
        keepNarration = narrationTable(pres) != null;
        List<Slide> slides = new ArrayList<Slide>();
        for (int i = 0; i < slidePaths.size(); i++) {
            String item = slidePaths.get(i);
            try {
                Slide s = slide(item, i + 1);
                if (s != null) {
                    slides.add(s);
                }
            } catch (RuntimeException e) { //NOPMD AvoidCatchingGenericException - one damaged slide must not lose the file
                warn("A slide that could not be read was left out: " + e.getMessage());
            }
        }
        unusedLayouts(pres);
        for (String item : raw) {
            warn(item);
        }
        long next = Math.max(seq, Math.max(maxNumber, slidePaths.size())) + 1;
        Recording rec = narration(pres, slidePaths);
        if (rec != null) {
            slides = restoreAdvance(pres, slidePaths, slides);
        } else if (!recordedNarration.isEmpty()) {
            rec = recordedByPowerPoint(slides);
        }
        Presentation deck = new Presentation(slideWidth, slideHeight, slides, theme, title, next,
                new ArrayList<String>(warnings));
        if (!layoutsRead.isEmpty()) {
            deck = deck.withLayouts(new ArrayList<Slide>(layoutsRead.values()));
        }
        if (masterRead != null) {
            deck = deck.withMaster(masterRead);
        }
        if (rec != null) {
            deck = deck.withRecording(rec);
        }
        // how each slide is written now, so a save over this package can put an unedited
        // slide's source part back verbatim (Slide.isUneditedSinceRead)
        for (Slide s : deck.slides) {
            s.readPrint = PptxWriter.fingerprint(deck, s);
            s.printed = true;
            s.pptxPrint = true;
        }
        return deck;
    }

    private Part part(String name) {
        if (name == null) {
            return null;
        }
        if (cache.containsKey(name)) {
            return cache.get(name);
        }
        cache.put(name, null);
        byte[] data = parts.get(name);
        if (data == null) {
            return null;
        }
        PptxNode root;
        try {
            root = PptxNode.parse(data, budget, raw);
        } catch (IOException e) {
            warn("The damaged part " + name + " was left out");
            return null;
        }
        if (root == null) {
            warn("The empty part " + name + " was left out");
            return null;
        }
        Part p = rels(new Part(name, root));
        cache.put(name, p);
        return p;
    }

    private Part related(Part p, String type) {
        String t = p.byType(type);
        if (t == null || t.equals(p.name)) {
            return null;
        }
        return part(t);
    }

    private Part rels(Part p) {
        int slash = p.name.lastIndexOf('/');
        String relsName = p.name.substring(0, slash + 1) + "_rels/"
                + p.name.substring(slash + 1) + ".rels";
        byte[] data = parts.get(relsName);
        if (data == null) {
            return p;
        }
        PptxNode root;
        try {
            root = PptxNode.parse(data, budget, raw);
        } catch (IOException e) {
            warn("The damaged relationships " + relsName + " were ignored");
            return p;
        }
        if (root == null) {
            return p;
        }
        List<PptxNode> all = root.all("Relationship");
        for (int i = 0; i < all.size() && i < MAX_RELS; i++) {
            PptxNode r = all.get(i);
            String id = r.attr("Id");
            String target = r.attr("Target");
            if (id == null || target == null) {
                continue;
            }
            p.order.add(id);
            p.types.put(id, r.attr("Type") == null ? "" : r.attr("Type"));
            if ("External".equals(r.attr("TargetMode"))) {
                p.externals.put(id, target);
            } else if (escapes(p.name, target)) {
                warn("A relationship pointing outside the file was ignored");
            } else {
                p.targets.put(id, ZipParts.resolve(p.name, target));
            }
        }
        return p;
    }

    private static boolean escapes(String base, String target) {
        if (target.startsWith("/")) {
            return target.indexOf("/../") >= 0 || target.endsWith("/..");
        }
        int depth = 0;
        for (int i = 0; i < base.length(); i++) {
            if (base.charAt(i) == '/') {
                depth++;
            }
        }
        int start = 0;
        for (int i = 0; i <= target.length(); i++) {
            if (i == target.length() || target.charAt(i) == '/') {
                String seg = target.substring(start, i);
                start = i + 1;
                if ("..".equals(seg)) {
                    depth--;
                    if (depth < 0) {
                        return true;
                    }
                } else if (seg.length() > 0 && !".".equals(seg) && i < target.length()) {
                    depth++;
                }
            }
        }
        return false;
    }

    private Theme theme(PptxNode root) {
        PptxNode el = root.child("themeElements");
        if (el == null) {
            return Theme.DEFAULT;
        }
        int[] colors = new int[12];
        for (int i = 0; i < 12; i++) {
            colors[i] = Theme.DEFAULT.color(i);
        }
        PptxNode scheme = el.child("clrScheme");
        if (scheme != null) {
            for (int i = 0; i < Theme.NAMES.length; i++) {
                PptxNode c = scheme.child(Theme.NAMES[i]);
                long v = PptxDrawing.color(c, this, PptxDrawing.NONE);
                if (v != PptxDrawing.NONE) {
                    colors[i] = PptxDrawing.rgb(v);
                }
            }
        }
        String major = null;
        String minor = null;
        PptxNode fonts = el.child("fontScheme");
        if (fonts != null) {
            PptxNode mj = fonts.path("majorFont", "latin");
            PptxNode mn = fonts.path("minorFont", "latin");
            major = mj == null ? null : mj.attr("typeface");
            minor = mn == null ? null : mn.attr("typeface");
        }
        return new Theme(root.attr("name"), colors, major, minor);
    }

    private Slide slide(String path, int n) {
        Part sp = part(path);
        if (sp == null || !"sld".equals(sp.root.name)) {
            warn("A slide part that is missing or not a slide was left out");
            return null;
        }
        Context c = new Context();
        c.part = sp;
        c.narration = keepNarration ? narrationShapes(sp.root) : null;
        c.slidePath = path;
        if (!keepNarration) {
            c.recorded = recordedNarrationShapes(sp.root);
            c.narration = c.recorded == null ? null : c.recorded.keySet();
        }
        c.layout = related(sp, "/slideLayout");
        if (c.layout == null) {
            warn("A slide whose layout is missing was read without one");
        } else {
            c.master = related(c.layout, "/slideMaster");
            if (c.master == null) {
                warn("A layout whose master is missing was read without one");
            }
        }
        String[] colorMap = colorMapOverride(sp.root);
        colorMapOverride = colorMap;
        PptxNode cSld = sp.root.child("cSld");
        List<SlideElement> own = cSld == null || cSld.child("spTree") == null
                ? new ArrayList<SlideElement>()
                : shapes(cSld.child("spTree"), c, identity(), 0);
        List<SlideElement> elements = new ArrayList<SlideElement>();
        if (!"0".equals(sp.root.attr("showMasterSp"))) {
            Part keep = c.part;
            c.inherited = true;
            if (c.master != null && c.layout != null
                    && !"0".equals(c.layout.root.attr("showMasterSp"))) {
                c.part = c.master;
                elements.addAll(shapes(c.master.root.path("cSld", "spTree"), c, identity(), 0));
            }
            if (c.layout != null) {
                c.part = c.layout;
                elements.addAll(shapes(c.layout.root.path("cSld", "spTree"), c, identity(), 0));
            }
            c.part = keep;
            c.inherited = false;
            // what the slide takes from its layout is the layout's artwork, which a change to
            // the layout replaces (SlideLayouts)
            for (int i = 0; i < elements.size(); i++) {
                seq++;
                SlideElement was = elements.get(i);
                SlideElement art = was.withId(SlideLayouts.ART + seq);
                art.source = was.source;
                art.sourceAt = was.sourceAt;
                elements.set(i, art);
            }
            for (SlideElement e : elements) {
                e.inherited = true;
            }
        }
        elements.addAll(own);
        Fill bg = background(sp);
        if (bg == null && c.layout != null) {
            bg = background(c.layout);
        }
        if (bg == null && c.master != null) {
            bg = background(c.master);
        }
        String layoutName = c.layout == null || c.layout.root.child("cSld") == null ? null
                : c.layout.root.child("cSld").attr("name");
        if (layoutName != null && emptyBlank(c.layout)) {
            // the blank layout every writer adds holds nothing: a slide on it has no layout
            layoutName = null;
        }
        if (layoutName != null && !layoutsRead.containsKey(c.layout.name)) {
            boolean taken = false;
            for (Slide l : layoutsRead.values()) {
                taken |= layoutName.equals(l.layout);
            }
            if (!taken) {
                layoutsRead.put(c.layout.name, layout(c, layoutName));
            }
        }
        Slide made = new Slide("s" + n, layoutName, bg, elements, notes(sp), transition(sp.root),
                builds(sp.root, c), "0".equals(sp.root.attr("show"))).withColorMapOverride(colorMap)
                .withSource(path);
        made.setComments(comments(sp));
        made.commentsRead = true;
        // the override is this slide's alone: parts read later resolve through their own map
        colorMapOverride = null;
        return made;
    }

    // a layout as the model holds it: its background, its artwork (and its master's) and a
    // shape for each placeholder, at the frame the layout gives it
    private Slide layout(Context c, String name) {
        Fill bg = background(c.layout);
        if (bg == null && c.master != null) {
            bg = background(c.master);
        }
        List<SlideElement> els = new ArrayList<SlideElement>();
        Part keep = c.part;
        boolean keepInherited = c.inherited;
        c.inherited = true;
        if (c.master != null && !"0".equals(c.layout.root.attr("showMasterSp"))) {
            c.part = c.master;
            // the master's artwork, copied in as SlideLayouts copies it, so a change to the
            // master replaces it
            for (SlideElement e : shapes(c.master.root.path("cSld", "spTree"), c, identity(), 0)) {
                seq++;
                SlideElement art = e.withId(SlideLayouts.ART + seq);
                art.source = e.source;
                art.sourceAt = e.sourceAt;
                els.add(art);
            }
        }
        if (c.master != null && masterRead == null) {
            masterRead = master(c);
        }
        c.part = c.layout;
        PptxNode tree = c.layout.root.path("cSld", "spTree");
        els.addAll(shapes(tree, c, identity(), 0));
        c.part = keep;
        c.inherited = keepInherited;
        for (int i = 0; tree != null && i < tree.children.size(); i++) {
            PptxNode sh = tree.children.get(i);
            PptxNode nv = nv(sh);
            PptxNode ph = nv == null ? null : nv.path("nvPr", "ph");
            if (ph == null) {
                continue;
            }
            String type = normalType(ph.attr("type"), false);
            if ("dt".equals(type) || "ftr".equals(type)) {
                continue;
            }
            float[] at = place(sh.path("spPr", "xfrm"), identity());
            if (at == null) {
                PptxNode mph = findPh(c.master, ph, false);
                at = mph == null ? null : place(mph.path("spPr", "xfrm"), identity());
            }
            if (at != null) {
                els.add(new ShapeElement(nextId('e'), type, "rect", at[0], at[1], at[2], at[3],
                        0, false, false, Fill.NO_FILL, LineStyle.NONE, masterText(c.master, type), type, null));
            }
        }
        return new Slide(nextId('l'), name, bg == null ? Fill.NO_FILL : bg, els, null, null, null,
                false);
    }

    private static boolean emptyBlank(Part layout) {
        PptxNode tree = layout.root.path("cSld", "spTree");
        return "blank".equals(layout.root.attr("type")) && (tree == null || tree.children.size() <= 2);
    }

    // the first master's layouts that no slide uses, which a deck keeps all the same (an empty
    // one, like the blank layout every writer adds, holds nothing to keep)
    private void unusedLayouts(Part pres) {
        Part m = related(pres, "/slideMaster");
        for (int i = 0; m != null && i < m.order.size(); i++) {
            String id = m.order.get(i);
            String t = m.types.get(id);
            String path = m.targets.get(id);
            if (t == null || !t.endsWith("/slideLayout") || path == null
                    || layoutsRead.containsKey(path)) {
                continue;
            }
            Part lp = part(path);
            PptxNode cs = lp == null ? null : lp.root.child("cSld");
            String name = cs == null ? null : cs.attr("name");
            PptxNode tree = cs == null ? null : cs.child("spTree");
            if (name == null || tree == null || tree.children.size() <= 2) {
                continue;
            }
            boolean taken = false;
            for (Slide l : layoutsRead.values()) {
                taken |= name.equals(l.layout);
            }
            if (!taken) {
                Context c = new Context();
                c.part = lp;
                c.layout = lp;
                c.master = m;
                try {
                    layoutsRead.put(path, layout(c, name));
                } catch (RuntimeException e) { //NOPMD AvoidCatchingGenericException - a damaged layout must not lose the file
                    warn("A layout that could not be read was left out: " + e.getMessage());
                }
            }
        }
    }

    // the master as the model holds it: its background, its artwork and a shape for each
    // title and body placeholder, at the master's frame and in the master's text style
    // the text styles a master placeholder carries: a prompt paragraph per level its
    // txStyles entry defines, formatted from that entry, so the layouts and slides that
    // follow the master read them and a re-saved deck writes them back
    private TextFrame masterText(Part master, String type) {
        boolean title = "title".equals(type);
        if (!title && !"body".equals(type)) {
            return null;
        }
        PptxNode styles = master.root.child("txStyles");
        PptxNode which = styles == null ? null : styles.child(title ? "titleStyle" : "bodyStyle");
        if (which == null) {
            return null;
        }
        StringBuilder xml = new StringBuilder("<p:txBody xmlns:a=\"http://schemas.openxmlformats.org/"
                + "drawingml/2006/main\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/"
                + "2006/main\"><a:bodyPr/>");
        int levels = 0;
        for (int i = 0; i < (title ? 1 : 9); i++) {
            if (which.child("lvl" + (i + 1) + "pPr") == null) {
                continue;
            }
            levels++;
            xml.append("<a:p><a:pPr lvl=\"").append(i).append("\"/><a:r><a:t>")
                    .append(title ? "Click to edit Master title style" : MASTER_LEVELS[Math.min(i, 4)])
                    .append("</a:t></a:r></a:p>");
        }
        if (levels == 0) {
            return null;
        }
        xml.append("</p:txBody>");
        try {
            PptxNode body = PptxNode.parse(xml.toString().getBytes("UTF-8"), new long[] {1 << 16},
                    new ArrayList<String>());
            PptxDrawing.Cascade cascade = new PptxDrawing.Cascade();
            cascade.title = title;
            cascade.lists.add(which);
            return PptxDrawing.text(body, cascade, this, master);
        } catch (IOException e) {
            return null;
        }
    }

    private static final String[] MASTER_LEVELS = {"Click to edit Master text styles", "Second level",
        "Third level", "Fourth level", "Fifth level"};

    private Slide master(Context c) {
        Fill bg = background(c.master);
        Part keep = c.part;
        boolean keepInherited = c.inherited;
        c.inherited = true;
        c.part = c.master;
        PptxNode tree = c.master.root.path("cSld", "spTree");
        List<SlideElement> els = new ArrayList<SlideElement>(shapes(tree, c, identity(), 0));
        c.part = keep;
        c.inherited = keepInherited;
        for (int i = 0; tree != null && i < tree.children.size(); i++) {
            PptxNode sh = tree.children.get(i);
            PptxNode nv = nv(sh);
            PptxNode ph = nv == null ? null : nv.path("nvPr", "ph");
            String type = ph == null ? null : normalType(ph.attr("type"), false);
            if (type == null || "dt".equals(type) || "ftr".equals(type) || "sldNum".equals(type)) {
                continue;
            }
            float[] at = place(sh.path("spPr", "xfrm"), identity());
            if (at != null) {
                els.add(new ShapeElement(nextId('e'), type, "rect", at[0], at[1], at[2], at[3],
                        0, false, false, Fill.NO_FILL, LineStyle.NONE, masterText(c.master, type), type, null));
            }
        }
        PptxNode cs = c.master.root.child("cSld");
        String name = cs == null ? null : cs.attr("name");
        return new Slide(nextId('m'), name == null || name.length() == 0 ? "Master" : name,
                bg == null ? Fill.NO_FILL : bg, els, null, null, null, false);
    }

    /// Name by author id, from the modern authors part or the legacy commentAuthors part.
    private Map<String, String> commentAuthorNames() {
        Map<String, String> out = new HashMap<String, String>();
        Part a = part("ppt/authors.xml");
        if (a != null) {
            for (PptxNode n : a.root.all("author")) {
                if (n.attr("id") != null) {
                    out.put(n.attr("id"), n.attr("name") == null ? "" : n.attr("name"));
                }
            }
        }
        Part l = part("ppt/commentAuthors.xml");
        if (l != null) {
            for (PptxNode n : l.root.all("cmAuthor")) {
                if (n.attr("id") != null) {
                    out.put(n.attr("id"), n.attr("name") == null ? "" : n.attr("name"));
                }
            }
        }
        return out;
    }

    private static String commentText(PptxNode body) {
        if (body == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (PptxNode p : body.all("p")) {
            if (!first) {
                sb.append('\n');
            }
            first = false;
            sb.append(p.allText());
        }
        return sb.toString();
    }

    private List<SlideComment> comments(Part sp) {
        List<SlideComment> out = new ArrayList<SlideComment>();
        Map<String, String> names = null;
        for (String id : sp.order) {
            String type = sp.types.get(id);
            String target = sp.targets.get(id);
            if (type == null || target == null || !type.endsWith("/relationships/comments")) {
                continue;
            }
            boolean modern = type.indexOf("2018/10") >= 0;
            Part cp = part(target);
            if (cp == null) {
                continue;
            }
            if (names == null) {
                names = commentAuthorNames();
            }
            if (modern) {
                readModern(cp, names, out);
            } else {
                readLegacy(cp, names, out);
            }
        }
        return out;
    }

    private static String authorOf(Map<String, String> names, String id) {
        String a = id == null ? null : names.get(id);
        return a == null ? "" : a;
    }

    private static PptxNode commentMeta(PptxNode n) {
        PptxNode ext = n.child("extLst");
        if (ext == null) {
            return null;
        }
        for (PptxNode e : ext.all("ext")) {
            if (PptxWriter.COMMENT_EXT.equals(e.attr("uri"))) {
                return e.child("m");
            }
        }
        return null;
    }

    private static String metaOr(PptxNode meta, String key, String fallback) {
        return meta != null && meta.attr(key) != null ? meta.attr(key) : fallback;
    }

    private static void modernOne(PptxNode n, String parent, double x, double y, boolean resolved,
            Map<String, String> names, List<SlideComment> out) {
        PptxNode meta = commentMeta(n);
        String id = metaOr(meta, "id", n.attr("id"));
        if (id == null) {
            id = "c" + (out.size() + 1);
        }
        out.add(new SlideComment(id, parent, authorOf(names, n.attr("authorId")),
                metaOr(meta, "date", n.attr("created")), commentText(n.child("txBody")),
                meta == null ? null : meta.attr("element"), x, y, resolved));
    }

    private void readModern(Part cp, Map<String, String> names, List<SlideComment> out) {
        for (PptxNode cm : cp.root.all("cm")) {
            PptxNode pos = cm.child("pos");
            double x = pos == null ? 0 : pos.num("x", 0) * EMU;
            double y = pos == null ? 0 : pos.num("y", 0) * EMU;
            boolean resolved = "resolved".equals(cm.attr("status")) || cm.flag("complete", false);
            int rootAt = out.size();
            modernOne(cm, null, x, y, resolved, names, out);
            String rootId = out.get(rootAt).id;
            String el = out.get(rootAt).elementId;
            PptxNode replies = cm.child("replyLst");
            if (replies != null) {
                for (PptxNode r : replies.all("reply")) {
                    modernOne(r, rootId, x, y, resolved, names, out);
                }
            }
            if (el != null) {
                // replies share the thread's element
                for (int i = rootAt + 1; i < out.size(); i++) {
                    SlideComment r = out.get(i);
                    if (r.elementId == null) {
                        out.set(i, new SlideComment(r.id, r.parentId, r.author, r.date, r.text, el,
                                r.x, r.y, r.resolved));
                    }
                }
            }
        }
    }

    private void readLegacy(Part cp, Map<String, String> names, List<SlideComment> out) {
        for (PptxNode cm : cp.root.all("cm")) {
            PptxNode pos = cm.child("pos");
            // legacy positions are in master units (1/576 inch); a point is 1/72
            double x = pos == null ? 0 : pos.num("x", 0) / 8;
            double y = pos == null ? 0 : pos.num("y", 0) / 8;
            PptxNode t = cm.child("text");
            out.add(new SlideComment("c" + (out.size() + 1), null, authorOf(names, cm.attr("authorId")),
                    cm.attr("dt"), t == null ? "" : t.text(), null, x, y, false));
        }
    }

    private static double[] identity() {
        return new double[] {EMU, 0, EMU, 0};
    }

    private List<SlideElement> shapes(PptxNode tree, Context c, double[] xf, int depth) {
        List<SlideElement> out = new ArrayList<SlideElement>();
        if (tree == null) {
            return out;
        }
        int place = -1;
        for (PptxNode s : tree.children) {
            place++;
            if (++c.shapes > MAX_SHAPES) { //NOPMD AssignmentInOperand - the count bounds a hostile slide
                warn("Shapes past " + MAX_SHAPES + " on a slide were left out");
                return out;
            }
            if ("AlternateContent".equals(s.name)) {
                PptxNode pick = s.child("Fallback");
                PptxNode ch = s.child("Choice");
                if (ch != null && PptxChart.CX_NS.equals(ch.path("graphicFrame", "graphic", "graphicData") == null
                        ? null : ch.path("graphicFrame", "graphic", "graphicData").attr("uri"))) {
                    // a chartex chart (a histogram): its fallback is only a picture or columns
                    pick = ch;
                }
                if (pick == null) {
                    pick = s.child("Choice");
                }
                List<SlideElement> picked = shapes(pick, c, xf, depth + 1);
                if (picked.size() == 1 && depth == 0
                        && !c.inherited && s.raw != null) {
                    // the whole choice as read: an application that reads the newer branch
                    // keeps it, while the shape stays unedited
                    picked.get(0).source = s.raw;
                    picked.get(0).sourceAt = place;
                }
                out.addAll(picked);
                continue;
            }
            if (depth == 0 && !c.inherited && c.narration != null && "pic".equals(s.name)
                    && s.path("nvPicPr", "cNvPr") != null
                    && c.narration.contains(s.path("nvPicPr", "cNvPr").attr("id"))) {
                if (c.recorded != null) {
                    recordedClip(s, c, c.slidePath);
                }
                continue;
            }
            try {
                SlideElement e = shape(s, c, xf, depth);
                if (e != null && depth == 0 && !c.inherited && s.raw != null) {
                    e.source = s.raw;
                    e.sourceAt = place;
                }
                if (e != null) {
                    out.add(e);
                }
            } catch (RuntimeException e) { //NOPMD AvoidCatchingGenericException - one damaged shape must not lose the slide
                warn("A shape that could not be read was left out: " + e.getMessage());
            }
        }
        return out;
    }

    /// An `a:outerShdw`: distance and blur in EMU, direction in 60000ths of a degree
    /// clockwise from pointing right, and its color with any alpha.
    private Shadow outerShadow(PptxNode shd) {
        long col = PptxDrawing.color(shd, this, PptxDrawing.NONE);
        return new Shadow(PptxDrawing.pt(PptxNode.number(shd.attr("dist"), 0)),
                (float) (PptxNode.number(shd.attr("dir"), 0) / 60000.0),
                PptxDrawing.pt(PptxNode.number(shd.attr("blurRad"), 0)),
                col == PptxDrawing.NONE ? 0 : PptxDrawing.rgb(col),
                col == PptxDrawing.NONE ? 1 : PptxDrawing.alpha(col));
    }

    private SlideElement shape(PptxNode s, Context c, double[] xf, int depth) {
        SlideElement e = shapeUnlocked(s, c, xf, depth);
        SlideElement out = e != null && isLocked(s) ? e.withLocked(true) : e;
        PptxNode shd = s.path("spPr", "effectLst", "outerShdw");
        if (out instanceof ShapeElement && shd != null) {
            out = ((ShapeElement) out).withShadow(outerShadow(shd));
        }
        if (out instanceof ShapeElement || out instanceof PictureElement) {
            String link = link(s, c);
            if (link != null) {
                out = out.withLink(link);
            }
        }
        if (out instanceof ShapeElement) {
            String style = PptxDrawing.styleSource(s.child("style"),
                    s.path("spPr", "effectLst") != null || s.path("spPr", "effectDag") != null);
            if (style != null) {
                out = ((ShapeElement) out).withStyleSource(style);
            }
        }
        return out;
    }

    // spLocks, picLocks, grpSpLocks or cxnSpLocks with noMove under the non-visual properties
    private static boolean isLocked(PptxNode s) {
        for (PptxNode nv : s.children) {
            if (!nv.name.startsWith("nv")) {
                continue;
            }
            for (PptxNode cnv : nv.children) {
                if (!cnv.name.startsWith("cNv") || "cNvPr".equals(cnv.name)) {
                    continue;
                }
                for (PptxNode l : cnv.children) {
                    if (l.name.endsWith("Locks") && ("1".equals(l.attr("noMove"))
                            || "true".equals(l.attr("noMove")))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private SlideElement shapeUnlocked(PptxNode s, Context c, double[] xf, int depth) {
        String n = s.name;
        if ("sp".equals(n) || "cxnSp".equals(n)) {
            return sp(s, c, xf);
        }
        if ("pic".equals(n)) {
            return pic(s, c, xf);
        }
        if ("graphicFrame".equals(n)) {
            return frame(s, c, xf);
        }
        if ("grpSp".equals(n)) {
            return group(s, c, xf, depth);
        }
        if ("nvGrpSpPr".equals(n) || "grpSpPr".equals(n) || "extLst".equals(n)) {
            return null;
        }
        warn("Slide content of kind " + n + " was left out");
        return null;
    }

    private String id(PptxNode cNvPr, Context c) {
        String rawId = cNvPr == null ? null : cNvPr.attr("id");
        String base;
        if (rawId != null && rawId.length() > 0 && rawId.length() < 10 && digits(rawId)) {
            base = "e" + rawId;
            maxNumber = Math.max(maxNumber, Long.parseLong(rawId));
        } else {
            base = nextId('e');
        }
        String id = base;
        for (int k = 2; c.used.contains(id); k++) {
            id = base + "_" + k;
        }
        c.used.add(id);
        if (!c.inherited && rawId != null) {
            c.spids.put(rawId, id);
        }
        return id;
    }

    private static boolean digits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    // a shape's or picture's click target: a web address, or a jump to a slide of the deck
    private String link(PptxNode s, Context c) {
        PptxNode cNvPr = null;
        for (PptxNode k : s.children) {
            if (k.name.startsWith("nv")) {
                cNvPr = k.child("cNvPr");
                break;
            }
        }
        PptxNode click = cNvPr == null || c.part == null ? null : cNvPr.child("hlinkClick");
        String rid = click == null ? null : click.attr("r:id");
        if (rid == null || rid.length() == 0) {
            return null;
        }
        String t = c.part.external(rid);
        if (t != null) {
            return t;
        }
        String jump = c.part.target(rid);
        return jump != null && slideIds.get(jump) != null ? "#" + slideIds.get(jump) : null;
    }

    private static String name(PptxNode cNvPr) {
        return cNvPr == null ? null : cNvPr.attr("name");
    }

    private static PptxNode nv(PptxNode s) {
        for (PptxNode c : s.children) {
            if (c.name.startsWith("nv") && c.name.endsWith("Pr")) {
                return c;
            }
        }
        return null;
    }

    /// x, y, w, h, rot, flipH, flipV of an `xfrm`, or null.
    private static float[] place(PptxNode xfrm, double[] xf) {
        if (xfrm == null) {
            return null;
        }
        PptxNode off = xfrm.child("off");
        PptxNode ext = xfrm.child("ext");
        if (off == null || ext == null) {
            return null;
        }
        float rot = (float) (xfrm.num("rot", 0) / 60000.0);
        return new float[] {(float) (xf[0] * off.num("x", 0) + xf[1]),
            (float) (xf[2] * off.num("y", 0) + xf[3]),
            (float) Math.max(0, xf[0] * ext.num("cx", 0)),
            (float) Math.max(0, xf[2] * ext.num("cy", 0)), rot,
            xfrm.flag("flipH", false) ? 1 : 0, xfrm.flag("flipV", false) ? 1 : 0};
    }

    private static String normalType(String t, boolean master) {
        if (t == null || "obj".equals(t)) {
            return "body";
        }
        if ("ctrTitle".equals(t)) {
            return "title";
        }
        if (master && "subTitle".equals(t)) {
            return "body";
        }
        return t;
    }

    /// The placeholder shape in a layout or master that `ph` inherits from.
    private static PptxNode findPh(Part p, PptxNode ph, boolean byIdx) {
        if (p == null || ph == null) {
            return null;
        }
        PptxNode tree = p.root.path("cSld", "spTree");
        if (tree == null) {
            return null;
        }
        String idx = ph.attr("idx");
        String type = ph.attr("type");
        PptxNode loose = null;
        for (int pass = 0; pass < 3; pass++) {
            for (PptxNode s : tree.children) {
                PptxNode nv = nv(s);
                PptxNode other = nv == null ? null : nv.path("nvPr", "ph");
                if (other == null) {
                    continue;
                }
                if (pass == 0) {
                    if (byIdx && idx != null && idx.equals(other.attr("idx"))) {
                        return s;
                    }
                } else if (pass == 1) {
                    if (normalType(type, false).equals(normalType(other.attr("type"), false))) {
                        return s;
                    }
                } else if (loose == null && normalType(type, true)
                        .equals(normalType(other.attr("type"), true))) {
                    loose = s;
                }
            }
        }
        return loose;
    }

    private static PptxNode phOf(PptxNode shape) {
        PptxNode nv = shape == null ? null : nv(shape);
        return nv == null ? null : nv.path("nvPr", "ph");
    }

    private static String placeholderName(PptxNode ph) {
        if (ph == null) {
            return null;
        }
        String t = normalType(ph.attr("type"), false);
        if ("title".equals(t)) {
            return ShapeElement.TITLE;
        }
        if ("subTitle".equals(t)) {
            return ShapeElement.SUBTITLE;
        }
        return "body".equals(t) ? ShapeElement.BODY : t;
    }

    private SlideElement sp(PptxNode s, Context c, double[] xf) {
        PptxNode nv = nv(s);
        PptxNode cNvPr = nv == null ? null : nv.child("cNvPr");
        PptxNode ph = nv == null ? null : nv.path("nvPr", "ph");
        if (c.inherited && ph != null) {
            return null;
        }
        PptxNode layoutPh = null;
        PptxNode masterPh = null;
        if (ph != null) {
            layoutPh = findPh(c.layout, ph, true);
            PptxNode lp = phOf(layoutPh);
            masterPh = findPh(c.master, lp == null ? ph : lp, false);
        }
        PptxNode[] chain = {masterPh, layoutPh, s};
        PptxNode spPr = s.child("spPr");
        float[] at = null;
        for (int i = 2; i >= 0 && at == null; i--) {
            PptxNode src = chain[i];
            at = src == null ? null : place(src.path("spPr", "xfrm"), xf);
        }
        if (at == null && ph != null && s.raw != null) {
            // a placeholder whose place neither it, its layout nor its master gives (a slide
            // number on a master with none): an application that reads it keeps it, so it
            // stays as an empty, unplaced element carrying the markup as read, which the
            // save over the source package writes back while the element is unedited
            return new ShapeElement(id(cNvPr, c), name(cNvPr), "rect", 0, 0, 0, 0, 0, false,
                    false, null, null, null, placeholderName(ph), null);
        }
        if (at == null) {
            warn("A shape with no position was left out");
            return null;
        }
        String geometry = "rect";
        float[] adjust = null;
        CustomGeometry custom = null;
        String customXml = null;
        for (int i = 0; i < 3; i++) {
            PptxNode props = chain[i] == null ? null : chain[i].child("spPr");
            PptxNode prst = props == null ? null : props.child("prstGeom");
            if (prst != null && prst.attr("prst") != null) {
                geometry = prst.attr("prst");
                adjust = adjust(prst.child("avLst"));
            } else if (props != null && props.child("custGeom") != null) {
                geometry = "rect";
                adjust = null;
                custom = PptxGeometry.read(props.child("custGeom"), at[2] * 12700.0,
                        at[3] * 12700.0);
                customXml = i == 2 && s.raw != null
                        ? PptxWriter.plainChild(s.raw, "a:custGeom") : null;
                if (custom == null) {
                    customXml = null;
                    warn("A freeform shape was read as a rectangle");
                }
            }
            if (prst != null && prst.attr("prst") != null) {
                custom = null;
                customXml = null;
            }
        }
        PptxNode style = s.child("style");
        long fillRef = PptxDrawing.color(style == null ? null : style.child("fillRef"), this,
                PptxDrawing.NONE);
        long lnRef = PptxDrawing.color(style == null ? null : style.child("lnRef"), this,
                PptxDrawing.NONE);
        Fill fill = null;
        for (int i = 2; i >= 0 && fill == null; i--) {
            PptxNode props = chain[i] == null ? null : chain[i].child("spPr");
            fill = PptxDrawing.fill(props, this, i == 2 ? c.part : i == 1 ? c.layout : c.master,
                    fillRef, at[2], at[3]);
        }
        if (fill == null && fillRef != PptxDrawing.NONE && style != null
                && style.child("fillRef").num("idx", 0) > 0) {
            fill = Fill.solid(PptxDrawing.rgb(fillRef)).withAlpha(PptxDrawing.alpha(fillRef));
        }
        LineStyle line = null;
        if (lnRef != PptxDrawing.NONE && style != null
                && style.child("lnRef").num("idx", 0) > 0) {
            line = new LineStyle(PptxDrawing.rgb(lnRef), 0.75f);
        }
        for (int i = 0; i < 3; i++) {
            PptxNode props = chain[i] == null ? null : chain[i].child("spPr");
            line = PptxDrawing.line(props == null ? null : props.child("ln"), this, lnRef, line);
        }
        PptxDrawing.Cascade cascade = new PptxDrawing.Cascade();
        String type = ph == null ? null : normalType(phOf(layoutPh) != null
                ? phOf(layoutPh).attr("type") : ph.attr("type"), false);
        cascade.title = "title".equals(type);
        PptxNode txStyles = c.master == null ? null : c.master.root.child("txStyles");
        if (txStyles != null) {
            String which = ph == null ? "otherStyle" : cascade.title ? "titleStyle"
                    : "body".equals(type) || "subTitle".equals(type) ? "bodyStyle" : "otherStyle";
            if (txStyles.child(which) != null) {
                cascade.lists.add(txStyles.child(which));
            }
        }
        cascade.masterLists = cascade.lists.size();
        for (int i = 0; i < 2; i++) {
            PptxNode body = chain[i] == null ? null : chain[i].child("txBody");
            if (body != null) {
                if (body.child("lstStyle") != null) {
                    cascade.lists.add(body.child("lstStyle"));
                }
                if (body.child("bodyPr") != null) {
                    cascade.bodies.add(body.child("bodyPr"));
                }
            }
        }
        cascade.fontColor = PptxDrawing.color(style == null ? null : style.child("fontRef"),
                this, PptxDrawing.NONE);
        TextFrame text = PptxDrawing.text(s.child("txBody"), cascade, this, c.part);
        String geom = geometry;
        if ("cxnSp".equals(s.name) && "straightConnector1".equals(geom)) {
            geom = "line";
        }
        if (spPr == null && ph == null) {
            warn("A shape with no properties was read with defaults");
        }
        ShapeElement out = new ShapeElement(id(cNvPr, c), name(cNvPr), geom, at[0], at[1],
                at[2], at[3], at[4], at[5] > 0, at[6] > 0, fill, line, text,
                placeholderName(ph), adjust);
        return custom == null ? out : out.withCustomGeometry(custom, customXml);
    }

    private static float[] adjust(PptxNode avLst) {
        if (avLst == null) {
            return null;
        }
        List<PptxNode> gds = avLst.all("gd");
        int n = Math.min(16, gds.size());
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            String f = gds.get(i).attr("fmla");
            double v = 0;
            if (f != null && f.startsWith("val ")) {
                v = PptxNode.number(f.substring(4), 0) / 100000.0;
            }
            out[i] = (float) Math.max(-100, Math.min(100, v));
        }
        return out;
    }

    private SlideElement pic(PptxNode s, Context c, double[] xf) {
        PptxNode nv = nv(s);
        PptxNode cNvPr = nv == null ? null : nv.child("cNvPr");
        PptxNode ph = nv == null ? null : nv.path("nvPr", "ph");
        if (c.inherited && ph != null) {
            return null;
        }
        float[] at = place(s.path("spPr", "xfrm"), xf);
        if (at == null && ph != null) {
            PptxNode lph = findPh(c.layout, ph, true);
            at = lph == null ? null : place(lph.path("spPr", "xfrm"), xf);
            if (at == null) {
                PptxNode mph = findPh(c.master, ph, false);
                at = mph == null ? null : place(mph.path("spPr", "xfrm"), xf);
            }
        }
        if (at == null) {
            warn("A picture with no position was left out");
            return null;
        }
        PptxNode blipFill = s.child("blipFill");
        PptxNode choice = blipFill == null ? s.child("AlternateContent") : null;
        if (choice != null) {
            // the image as a choice of markups (a Mac PowerPoint's PDF with a bitmap
            // fallback): the fallback is the one every reader can show, and the element's
            // source keeps the choice for a carrying save
            PptxNode pick = choice.child("Fallback");
            blipFill = pick == null ? null : pick.child("blipFill");
            if (blipFill == null) {
                pick = choice.child("Choice");
                blipFill = pick == null ? null : pick.child("blipFill");
            }
        }
        Picture p = blipFill == null ? null : PptxDrawing.picture(blipFill, this, c.part, at[2],
                at[3], cNvPr == null ? null : cNvPr.attr("descr"));
        if (p == null) {
            // a picture with no image at all still paints its frame's fill and outline, as
            // PowerPoint shows it: read it as the shape it draws rather than leave it out
            PptxNode spPr = s.child("spPr");
            boolean noImage = blipFill == null || blipFill.child("blip") == null;
            if (noImage && spPr != null && (spPr.child("solidFill") != null
                    || spPr.child("gradFill") != null || spPr.child("pattFill") != null
                    || spPr.child("ln") != null)) {
                return sp(s, c, xf);
            }
            return null;
        }
        PptxNode src = blipFill.child("srcRect");
        float[] crop = new float[4];
        if (src != null) {
            String[] k = {"l", "t", "r", "b"};
            for (int i = 0; i < 4; i++) {
                crop[i] = (float) Math.max(0, Math.min(0.99, src.num(k[i], 0) / 100000.0));
            }
        }
        LineStyle line = PptxDrawing.line(s.path("spPr", "ln"), this, PptxDrawing.NONE, null);
        PictureElement pe = new PictureElement(id(cNvPr, c), name(cNvPr), p, at[0], at[1], at[2], at[3],
                at[4], at[5] > 0, at[6] > 0, crop[0], crop[1], crop[2], crop[3], line);
        Picture clip = nv == null ? null : clip(nv.child("nvPr"), c, at);
        SlideElement out = clip == null ? pe : pe.withMedia(clip);
        // the blip's alphaModFix is the whole picture's opacity
        PptxNode amf = blipFill.path("blip", "alphaModFix");
        double amt = amf == null ? 100000 : amf.num("amt", 100000);
        return amt >= 100000 ? out : out.withOpacity((float) Math.max(0, amt / 100000.0));
    }

    // the ids of the shapes a slide's timing flags as narration (p:audio isNarration)
    private static Set<String> narrationShapes(PptxNode sld) {
        PptxNode root = sld.path("timing", "tnLst", "par", "cTn", "childTnLst");
        if (root == null) {
            return null;
        }
        Set<String> out = null;
        for (PptxNode a : root.all("audio")) {
            PptxNode tgt = a.path("cMediaNode", "tgtEl", "spTgt");
            if ("1".equals(a.attr("isNarration")) && tgt != null && tgt.attr("spid") != null) {
                if (out == null) {
                    out = new HashSet<String>();
                }
                out.add(tgt.attr("spid"));
            }
        }
        return out;
    }

    // The narration shapes of a slide PowerPoint's "Record Slide Show" wrote, by id, with the
    // delay each starts at. PowerPoint marks them twice: the timing's p:audio says
    // isNarration="1", and its media node hides the shape when it is not playing
    // (showWhenStopped="0"). An ordinary hidden sound lacks the first, so a slide without
    // both markers keeps its sounds as clips.
    private static Map<String, Long> recordedNarrationShapes(PptxNode sld) {
        PptxNode root = sld.path("timing", "tnLst", "par", "cTn", "childTnLst");
        if (root == null) {
            return null;
        }
        Map<String, Long> out = null;
        for (PptxNode a : root.all("audio")) {
            PptxNode media = a.child("cMediaNode");
            PptxNode tgt = media == null ? null : media.path("tgtEl", "spTgt");
            if ("1".equals(a.attr("isNarration")) && tgt != null
                    && "0".equals(media.attr("showWhenStopped")) && tgt.attr("spid") != null) {
                if (out == null) {
                    out = new HashMap<String, Long>();
                }
                out.put(tgt.attr("spid"), Long.valueOf(0));
            }
        }
        if (out != null) {
            playDelays(root, 0, out);
        }
        return out;
    }

    // the delay of each "playFrom" command on a narration shape, summed down the time nodes
    // holding it; a shape no command starts plays from the slide's start
    private static void playDelays(PptxNode n, long at, Map<String, Long> shapes) {
        for (PptxNode c : n.children) {
            long here = at;
            if ("cTn".equals(c.name)) {
                PptxNode cond = c.path("stCondLst", "cond");
                double d = cond == null ? 0 : cond.num("delay", 0);
                here += (long) Math.max(0, Math.min(86400000, d));
            }
            if ("cmd".equals(c.name) && c.attr("cmd") != null && c.attr("cmd").startsWith("playFrom")) {
                PptxNode tgt = c.path("cBhvr", "tgtEl", "spTgt");
                String spid = tgt == null ? null : tgt.attr("spid");
                if (spid != null && shapes.containsKey(spid)) {
                    shapes.put(spid, Long.valueOf(here));
                }
                continue;
            }
            playDelays(c, here, shapes);
        }
    }

    // keeps the sound of one PowerPoint narration shape for the recording
    private void recordedClip(PptxNode pic, Context c, String slidePath) {
        Picture clip = clip(pic.path("nvPicPr", "nvPr"), c, new float[] {0, 0, 1, 1}, true);
        String id = slideIds.get(slidePath);
        if (clip == null || id == null) {
            warn("A recorded narration's audio is missing from the file");
            return;
        }
        List<Object[]> l = recordedNarration.get(id);
        if (l == null) {
            l = new ArrayList<Object[]>();
            recordedNarration.put(id, l);
        }
        Long delay = c.recorded.get(pic.path("nvPicPr", "cNvPr").attr("id"));
        l.add(new Object[] {clip, delay == null ? Long.valueOf(0) : delay});
    }

    // The recording a deck PowerPoint recorded amounts to: the shown slides in order, each
    // for its recorded timing (advTm), each narration sound at its slide's start plus its
    // delay. The first slide without a timing is where the show stops. PowerPoint keeps no
    // moments for the builds it saw, so the recording advances whole slides.
    private Recording recordedByPowerPoint(List<Slide> slides) {
        List<Object[]> steps = new ArrayList<Object[]>();
        long t = 0;
        for (Slide s : slides) {
            if (s.hidden) {
                continue;
            }
            steps.add(new Object[] {s.id, Long.valueOf(t)});
            int adv = s.transition == null ? -1 : s.transition.advanceAfter;
            if (adv < 0) {
                break;
            }
            t += adv;
        }
        // the show runs on at least until its last narration has begun, which a delay on
        // the untimed last slide puts past that slide's start
        long end = t;
        for (Object[] st : steps) {
            List<Object[]> l = recordedNarration.get((String) st[0]);
            for (int i = 0; l != null && i < l.size(); i++) {
                end = Math.max(end, ((Long) st[1]).longValue() + ((Long) l.get(i)[1]).longValue());
            }
        }
        Recording rec = new Recording(end);
        for (Object[] st : steps) {
            String id = (String) st[0];
            long at = ((Long) st[1]).longValue();
            rec.addStep(at, id, 0);
            List<Object[]> l = recordedNarration.get(id);
            for (int i = 0; l != null && i < l.size(); i++) {
                rec.addAudio(at + ((Long) l.get(i)[1]).longValue(), (Picture) l.get(i)[0]);
            }
        }
        return rec.audioSegments() == 0 ? null : rec;
    }

    // the recorded narration PptxWriter keeps in an extension of presentation.xml: its steps
    // by slide number, each audio segment by media part. A narration PowerPoint itself
    // recorded has no such table; see recordedByPowerPoint.
    private Recording narration(Part pres, List<String> slidePaths) {
        PptxNode table = narrationTable(pres);
        if (table == null) {
            return null;
        }
        Recording rec = new Recording((long) table.num("duration", 0));
        for (PptxNode step : table.all("step")) {
            int n = (int) step.num("slide", 0);
            String id = n < 1 || n > slidePaths.size() ? null : slideIds.get(slidePaths.get(n - 1));
            if (id != null) {
                rec.addStep((long) step.num("at", 0), id, (int) step.num("build", 0));
            }
        }
        for (PptxNode audio : table.all("audio")) {
            String target = audio.attr("target");
            Picture clip = target == null || target.indexOf("..") >= 0 ? null
                    : clipPicture("ppt/" + target, 1, 1, narrationMime(target));
            if (clip == null) {
                warn("A recorded narration's audio is missing from the file");
            } else {
                rec.addAudio((long) audio.num("at", 0), clip);
            }
        }
        return rec.steps() == 0 && rec.audioSegments() == 0 ? null : rec;
    }

    // a narration is sound alone, whatever its container: a player handed a video type would
    // open a video surface for it
    private static String narrationMime(String target) {
        if (target.endsWith(".m4a")) {
            return "audio/mp4";
        }
        if (target.endsWith(".wav")) {
            return "audio/wav";
        }
        String m = PptxDrawing.mime(target);
        return m.startsWith("video/") ? "audio/" + m.substring(6) : m;
    }

    private static PptxNode narrationTable(Part pres) {
        PptxNode list = pres.root.child("extLst");
        for (int i = 0; list != null && i < list.children.size(); i++) {
            PptxNode ext = list.children.get(i);
            if (PptxWriter.NARRATION_EXT.equals(ext.attr("uri")) && ext.child("recording") != null) {
                return ext.child("recording");
            }
        }
        return null;
    }

    // each slide's advance as it was before the recording's timing replaced it
    private List<Slide> restoreAdvance(Part pres, List<String> slidePaths, List<Slide> slides) {
        PptxNode table = narrationTable(pres);
        List<Slide> out = new ArrayList<Slide>(slides);
        for (PptxNode adv : table.all("advance")) {
            int n = (int) adv.num("slide", 0);
            String id = n < 1 || n > slidePaths.size() ? null : slideIds.get(slidePaths.get(n - 1));
            for (int i = 0; id != null && i < out.size(); i++) {
                Slide s = out.get(i);
                if (id.equals(s.id) && s.transition != null
                        && s.transition.advanceAfter == (int) adv.num("ms", -1)) {
                    Transition t = s.transition.withAdvanceAfter((int) adv.num("was", -1));
                    out.set(i, s.withTransition(Transition.DEFAULT.equals(t) ? null : t));
                }
            }
        }
        return out;
    }

    // the video or sound a picture is the poster of: the embedded media PowerPoint 2010 writes,
    // or else the video or audio link when it points inside the file
    private Picture clip(PptxNode nvPr, Context c, float[] at) {
        return clip(nvPr, c, at, false);
    }

    // as above; a narration's clip is typed as sound whatever its container
    private Picture clip(PptxNode nvPr, Context c, float[] at, boolean narration) {
        if (nvPr == null) {
            return null;
        }
        PptxNode link = nvPr.child("videoFile");
        if (link == null) {
            link = nvPr.child("audioFile");
        }
        PptxNode embedded = nvPr.path("extLst", "ext", "media");
        String rid = embedded != null ? embedded.attr("r:embed") : link != null ? link.attr("r:link") : null;
        if (rid == null) {
            return null;
        }
        String target = c.part.target(rid);
        return clipPicture(target, at[2], at[3], target == null ? null
                : narration ? narrationMime(target) : PptxDrawing.mime(target));
    }

    // the clip a media part holds: left in the file when the read was from a path
    private Picture clipPicture(String target, float w, float h, String mime) {
        ClipSource left = target == null ? null : media.get(target);
        if (left != null) {
            Picture p = streamed.get(target);
            if (p == null) {
                p = Picture.streamed(nextId('b'), left, mime, Math.max(1, w),
                        Math.max(1, h));
                streamed.put(target, p);
            }
            return p;
        }
        byte[] bytes = target == null ? null : data(target);
        if (bytes == null || bytes.length == 0) {
            warn("A video or sound outside the file was read as its poster picture");
            return null;
        }
        return new Picture(nextId('b'), bytes, mime, Math.max(1, w), Math.max(1, h),
                null);
    }

    private SlideElement frame(PptxNode s, Context c, double[] xf) {
        PptxNode nv = nv(s);
        PptxNode cNvPr = nv == null ? null : nv.child("cNvPr");
        float[] at = place(s.child("xfrm"), xf);
        if (at == null) {
            warn("A table or chart with no position was left out");
            return null;
        }
        PptxNode data = s.path("graphic", "graphicData");
        if (data == null) {
            warn("An empty graphic frame was left out");
            return null;
        }
        PptxNode tbl = data.child("tbl");
        if (tbl != null) {
            Table t = PptxChartReader.table(tbl, this, c.part, new PptxDrawing.Cascade());
            return t == null ? null : new TableElement(id(cNvPr, c), name(cNvPr), t, at[0],
                    at[1], at[2], at[3], at[4]);
        }
        PptxNode chart = data.child("chart");
        if (chart != null) {
            String target = c.part.target(chart.attr("r:id"));
            Part cp = target == null ? null : part(target);
            if (cp == null) {
                warn("A chart whose data is missing was left out");
                return null;
            }
            if (PptxChart.CX_NS.equals(data.attr("uri"))) {
                return PptxChartReader.histogram(cp.root, id(cNvPr, c), name(cNvPr), at[0], at[1],
                        at[2], at[3], this);
            }
            return PptxChartReader.chart(cp.root, id(cNvPr, c), name(cNvPr), at[0], at[1], at[2],
                    at[3], this);
        }
        PptxNode relIds = data.child("relIds");
        if (relIds != null) {
            SlideElement d = diagram(relIds, c, xf, at, cNvPr);
            if (d != null) {
                return d;
            }
            PptxNode nvPr = nv == null ? null : nv.child("nvPr");
            if (s.raw != null && nvPr != null && nvPr.child("ph") != null) {
                // a placeholder diagram frame with no drawing part (an older PowerPoint saved
                // none): an element without a picture keeps its place, so a carrying save puts
                // the frame and its data back while it is unedited. Any other diagram frame
                // the model does not read is carried as an unread frame instead; making an
                // element of it too would write it twice
                return new EmbeddedPartElement(id(cNvPr, c), name(cNvPr), "diagram", "diagram",
                        null, at[0], at[1], at[2], at[3], at[4]);
            }
            warn("A SmartArt diagram was left out");
        } else if (data.child("oleObj") != null || data.find("oleObj") != null) {
            // the preview may stand in the fallback of a choice of markups
            PptxNode preview = data.find("pic");
            SlideElement p = preview == null ? null : pic(preview, c, xf);
            if (p instanceof PictureElement) {
                // the preview picture at the frame's place; a carrying save puts the object
                // itself back while the element is unedited
                return new PictureElement(id(cNvPr, c), name(cNvPr),
                        ((PictureElement) p).picture, at[0], at[1], at[2], at[3], at[4], false, false,
                        0, 0, 0, 0, null);
            }
            if (preview == null) {
                // an object whose preview is a legacy (VML) drawing the model does not read:
                // an element without a picture keeps its place, so a carrying save puts the
                // object back while it is unedited and a deleted one stays deleted
                return new EmbeddedPartElement(id(cNvPr, c), name(cNvPr), "ole", "object", null,
                        at[0], at[1], at[2], at[3], at[4]);
            }
            warn("An embedded object was left out");
        } else if (data.child("legacyDrawing") != null && s.raw != null) {
            // a shape kept only as a legacy (VML) drawing, an organization chart of an older
            // PowerPoint: the model does not read VML, so an element without a picture keeps
            // its place and a carrying save puts the frame and its drawing back while unedited
            return new EmbeddedPartElement(id(cNvPr, c), name(cNvPr), "legacy", "legacy", null,
                    at[0], at[1], at[2], at[3], at[4]);
        } else {
            warn("A graphic frame of an unknown kind was left out");
        }
        return null;
    }

    /// A SmartArt frame read as the group of shapes its drawing part (the picture PowerPoint
    /// saved of the diagram) holds, at the frame's place, or null when there is no drawing.
    private SlideElement diagram(PptxNode relIds, Context c, double[] xf, float[] at,
            PptxNode cNvPr) {
        String dmTarget = c.part.target(relIds.attr("r:dm"));
        Part dm = dmTarget == null ? null : part(dmTarget);
        PptxNode extLst = dm == null ? null : dm.root.child("extLst");
        // the drawing is named in an extension, which a plain find does not enter
        PptxNode ext = extLst == null ? null : extLst.find("dataModelExt");
        String drawingTarget = ext == null ? null : c.part.target(ext.attr("relId"));
        Part dp = drawingTarget == null ? null : part(drawingTarget);
        PptxNode tree = dp == null ? null : dp.root.find("spTree");
        if (tree == null) {
            return null;
        }
        // drawing coordinates start at the frame's own place
        double[] inner = {xf[0], at[0], xf[2], at[1]};
        Part was = c.part;
        List<SlideElement> kids;
        c.part = dp;
        try {
            kids = shapes(tree, c, inner, 1);
        } finally {
            c.part = was;
        }
        if (kids.isEmpty()) {
            return null;
        }
        return new GroupElement(id(cNvPr, c), name(cNvPr), kids, at[0], at[1], at[2], at[3],
                at[4], false, false);
    }

    private SlideElement group(PptxNode s, Context c, double[] xf, int depth) {
        if (depth >= MAX_GROUP_DEPTH) {
            warn("Groups nested deeper than " + MAX_GROUP_DEPTH + " were left out");
            return null;
        }
        PptxNode nv = nv(s);
        PptxNode cNvPr = nv == null ? null : nv.child("cNvPr");
        PptxNode xfrm = s.path("grpSpPr", "xfrm");
        double[] inner = xf;
        float[] at = place(xfrm, xf);
        if (xfrm != null && at != null) {
            PptxNode off = xfrm.child("off");
            PptxNode ext = xfrm.child("ext");
            PptxNode chOff = xfrm.child("chOff");
            PptxNode chExt = xfrm.child("chExt");
            double sx = 1;
            double sy = 1;
            double cx = 0;
            double cy = 0;
            if (chOff != null && chExt != null) {
                double ccx = chExt.num("cx", 0);
                double ccy = chExt.num("cy", 0);
                sx = ccx > 0 ? ext.num("cx", 0) / ccx : 1;
                sy = ccy > 0 ? ext.num("cy", 0) / ccy : 1;
                cx = chOff.num("x", 0);
                cy = chOff.num("y", 0);
            }
            inner = new double[] {xf[0] * sx, xf[0] * (off.num("x", 0) - cx * sx) + xf[1],
                xf[2] * sy, xf[2] * (off.num("y", 0) - cy * sy) + xf[3]};
        }
        String id = id(cNvPr, c);
        List<SlideElement> kids = shapes(s, c, inner, depth + 1);
        if (kids.isEmpty()) {
            return null;
        }
        if (at == null) {
            GroupElement g = GroupElement.of(id, kids);
            return new GroupElement(id, name(cNvPr), kids, g.x, g.y, g.width, g.height, 0,
                    false, false);
        }
        return new GroupElement(id, name(cNvPr), kids, at[0], at[1], at[2], at[3], at[4],
                at[5] > 0, at[6] > 0);
    }

    /// The color map override of the slide being read, or null; scheme colors resolve through it.
    String[] colorMapOverride;

    // the twelve names of a slide's overrideClrMapping, or null when it keeps the master's map
    private static String[] colorMapOverride(PptxNode root) {
        PptxNode o = root.path("clrMapOvr", "overrideClrMapping");
        if (o == null) {
            return null;
        }
        String[] keys = Slide.COLOR_MAP_KEYS;
        String[] out = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            String v = o.attr(keys[i]);
            if (v == null || v.length() == 0) {
                return null;
            }
            out[i] = v;
        }
        return out;
    }

    /// The theme color name `name` maps to on the slide being read: through its color map
    /// override when it has one, else unchanged.
    String mapScheme(String name) {
        String[] m = colorMapOverride;
        if (m == null || name == null) {
            return name;
        }
        String[] keys = Slide.COLOR_MAP_KEYS;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(name)) {
                return m[i];
            }
        }
        return name;
    }

    private Fill background(Part p) {
        PptxNode bg = p.root.path("cSld", "bg");
        if (bg == null) {
            return null;
        }
        PptxNode pr = bg.child("bgPr");
        if (pr != null) {
            Fill f = PptxDrawing.fill(pr, this, p, PptxDrawing.NONE, slideWidth, slideHeight);
            if (f != null) {
                return f;
            }
        }
        PptxNode ref = bg.child("bgRef");
        if (ref != null) {
            long c = PptxDrawing.color(ref, this, PptxDrawing.NONE);
            if (c != PptxDrawing.NONE) {
                if (ref.num("idx", 0) > 1001) {
                    warn("A theme background was read as its main color");
                }
                return Fill.solid(PptxDrawing.rgb(c));
            }
        }
        return null;
    }

    private List<Block> notes(Part sp) {
        Part np = related(sp, "/notesSlide");
        if (np == null) {
            return null;
        }
        PptxNode tree = np.root.path("cSld", "spTree");
        if (tree == null) {
            return null;
        }
        List<PptxNode> shapes = tree.all("sp");
        for (PptxNode item : shapes) {
            PptxNode ph = phOf(item);
            if (ph != null && "body".equals(ph.attr("type"))) {
                return PptxDrawing.blocks(item.child("txBody"),
                        new PptxDrawing.Cascade(), this, np);
            }
        }
        return null;
    }

    private Transition transition(PptxNode sld) {
        PptxNode t = sld.child("transition");
        PptxNode alt = sld.child("AlternateContent");
        if (t == null && alt != null) {
            PptxNode choice = alt.child("Choice");
            PptxNode ct = choice == null ? null : choice.child("transition");
            if (ct != null && kind(ct) != null) {
                t = ct;
            } else {
                PptxNode fb = alt.child("Fallback");
                t = fb == null ? ct : fb.child("transition");
            }
        }
        if (t == null) {
            return null;
        }
        String spd = t.attr("spd");
        int duration = "slow".equals(spd) ? 1000 : "med".equals(spd) ? 750 : 500;
        if (t.attr("dur") != null) {
            duration = (int) Math.max(0, Math.min(60000, t.num("dur", duration)));
        }
        boolean click = t.flag("advClick", true);
        int after = t.attr("advTm") == null ? -1
                : (int) Math.max(0, Math.min(Integer.MAX_VALUE, t.num("advTm", 0)));
        String type = Transition.NONE;
        String dir = Transition.FROM_RIGHT;
        PptxNode effect = null;
        for (PptxNode e : t.children) {
            if (!"sndAc".equals(e.name) && !"extLst".equals(e.name)) {
                effect = e;
                break;
            }
        }
        if (effect != null) {
            String k = kind(t);
            if (k == null) {
                warn("A slide transition of kind " + effect.name + " was read as a fade");
                type = Transition.FADE;
            } else {
                type = k;
            }
            String d = effect.attr("dir");
            // OOXML names the way the slide moves, the model where it comes from: dir="l"
            // slides toward the left, in from the right, which is the default
            if ("r".equals(d)) {
                dir = Transition.FROM_LEFT;
            } else if ("u".equals(d)) {
                dir = Transition.FROM_BOTTOM;
            } else if ("d".equals(d)) {
                dir = Transition.FROM_TOP;
            }
        } else if (after < 0 && click && (alt == null || alt.raw == null || sld.child("transition") != null)
                && t.raw == null) {
            // no transition; a choice of markups, or a transition element, is kept as read
            return null;
        }
        Transition read = new Transition(type, duration, dir, click, after);
        if (sld.child("transition") == null && alt != null && alt.raw != null) {
            read.source = alt.raw;
        } else if (t.raw != null) {
            // the markup as read (sound, extensions, kinds the model has no name for, exact
            // speeds); any change makes a copy without it, which is written from the model
            read.source = t.raw;
        }
        return read;
    }

    private static String kind(PptxNode t) {
        for (int i = 0; i < t.children.size(); i++) {
            String n = t.children.get(i).name;
            PptxNode c = t.children.get(i);
            for (int k = 0; k < Transition.PPTX_KINDS.length; k++) {
                String[] row = Transition.PPTX_KINDS[k];
                if (row[2].equals(n) && (row[3] == null || row[3].equals(c.attr("prst")))) {
                    return row[0];
                }
            }
            if ("fade".equals(n)) {
                return Transition.FADE;
            }
            if ("push".equals(n)) {
                return Transition.PUSH;
            }
            if ("cover".equals(n)) {
                return Transition.COVER;
            }
            if ("pull".equals(n)) {
                return Transition.UNCOVER;
            }
            if ("wipe".equals(n)) {
                return Transition.WIPE;
            }
            if ("zoom".equals(n)) {
                return Transition.ZOOM;
            }
            if ("morph".equals(n)) {
                // PowerPoint's Morph (p159, inside a choice whose fallback is a fade)
                return Transition.MAGIC_MOVE;
            }
        }
        return null;
    }

    private List<Build> builds(PptxNode sld, Context c) {
        PptxNode timing = sld.child("timing");
        List<Build> out = new ArrayList<Build>();
        if (timing != null) {
            collect(timing, c, out, 0);
            return byParagraph(timing, c, out);
        }
        return out;
    }

    private void collect(PptxNode at, Context c, List<Build> out, int depth) {
        if (depth > 64 || out.size() >= 1000) {
            return;
        }
        if ("cTn".equals(at.name) && at.attr("presetClass") != null) {
            Build b = build(at, c);
            if (b != null) {
                out.add(b);
            }
            return;
        }
        for (int i = 0; i < at.children.size(); i++) {
            collect(at.children.get(i), c, out, depth + 1);
        }
    }

    // an action build: the preset says which, the behaviour carries the amount
    private Build action(PptxNode ctn, String elementId, String cls, int preset) {
        String effect;
        float amount = 0;
        float toX = 0;
        float toY = 0;
        if ("path".equals(cls)) {
            effect = Build.MOVE;
            PptxNode m = ctn.find("animMotion");
            float[] end = m == null ? null : pathEnd(m.attr("path"));
            if (end != null) {
                toX = end[0] * slideWidth;
                toY = end[1] * slideHeight;
            }
        } else if (preset == 8) {
            effect = Build.ROTATE;
            PptxNode r = ctn.find("animRot");
            amount = r == null ? 360 : (float) r.num("by", 21600000) / 60000f;
        } else if (preset == 6) {
            effect = Build.SCALE;
            PptxNode by = ctn.find("by");
            amount = by == null ? 1.5f : (float) by.num("x", 150000) / 100000f;
        } else if (preset == 9) {
            effect = Build.OPACITY;
            PptxNode a = ctn.find("anim");
            amount = a == null ? 0.5f : (float) a.num("to", 0.5);
        } else if (preset == 32) {
            effect = Build.JIGGLE;
        } else {
            effect = Build.PULSE;
        }
        String node = ctn.attr("nodeType");
        String trigger = "withEffect".equals(node) ? Build.WITH_PREVIOUS
                : "afterEffect".equals(node) ? Build.AFTER_PREVIOUS : Build.ON_CLICK;
        int duration = longest(ctn, -1);
        duration = duration < 0 ? 500 : Math.min(60000, duration);
        PptxNode cond = ctn.path("stCondLst", "cond");
        int delay = cond == null ? 0 : (int) Math.max(0, Math.min(60000, cond.num("delay", 0)));
        return new Build(elementId, Build.EMPHASIS, effect, trigger, duration, delay, null,
                amount, toX, toY);
    }

    // an effect lasts as long as its longest behaviour; the one-tick visibility set that
    // comes first is not its length
    private static int longest(PptxNode at, int best) {
        for (int i = 0; i < at.children.size(); i++) {
            PptxNode c = at.children.get(i);
            if ("cTn".equals(c.name) && c.attr("dur") != null) {
                best = Math.max(best, (int) Math.max(0, c.num("dur", 0)));
            }
            best = longest(c, best);
        }
        return best;
    }

    // the last point of a motion path, as fractions of the slide: "M 0 0 L 0.25 0 E"
    static float[] pathEnd(String path) {
        if (path == null) {
            return null;
        }
        float[] nums = new float[2];
        int count = 0;
        int i = 0;
        int n = path.length();
        while (i < n) {
            char ch = path.charAt(i);
            if (ch == '-' || ch == '.' || (ch >= '0' && ch <= '9')) {
                int j = i + 1;
                while (j < n && (path.charAt(j) == '.'
                        || (path.charAt(j) >= '0' && path.charAt(j) <= '9'))) {
                    j++;
                }
                nums[count % 2] = (float) parseNumber(path.substring(i, j));
                count++;
                i = j;
            } else {
                i++;
            }
        }
        return count >= 2 ? nums : null;
    }

    private static double parseNumber(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private Build build(PptxNode ctn, Context c) {
        String cls = ctn.attr("presetClass");
        String kind;
        if ("entr".equals(cls)) {
            kind = Build.ENTRANCE;
        } else if ("exit".equals(cls)) {
            kind = Build.EXIT;
        } else if ("emph".equals(cls) || "path".equals(cls)) {
            kind = Build.EMPHASIS;
        } else {
            warn("An animation of class " + cls + " was left out");
            return null;
        }
        PptxNode tgt = ctn.find("spTgt");
        String elementId = tgt == null ? null : c.spids.get(tgt.attr("spid"));
        if (elementId == null) {
            warn("An animation of a shape that is not on its slide was left out");
            return null;
        }
        int preset = (int) ctn.num("presetID", 1);
        String effect;
        if (Build.EMPHASIS.equals(kind)) {
            return action(ctn, elementId, cls, preset);
        }
        if (preset == 9) {
            effect = Build.DISSOLVE;
        } else if (preset == 47) {
            effect = Build.MOVE_IN;
        } else if (preset == 23) {
            effect = Build.SCALE;
        } else if (preset == 26) {
            effect = Build.POP;
        } else if (preset == 1) {
            effect = Build.APPEAR;
        } else if (preset == 10) {
            effect = Build.FADE;
        } else if (preset == 2) {
            effect = Build.FLY;
        } else if (preset == 53) {
            effect = Build.ZOOM;
        } else if (preset == 22) {
            effect = Build.WIPE;
        } else {
            warn("An animation effect PowerPoint numbers " + preset + " was read as a fade");
            effect = Build.FADE;
        }
        String node = ctn.attr("nodeType");
        String trigger = "withEffect".equals(node) ? Build.WITH_PREVIOUS
                : "afterEffect".equals(node) ? Build.AFTER_PREVIOUS : Build.ON_CLICK;
        int duration = longest(ctn, -1);
        duration = duration < 0 ? 500 : Math.min(60000, duration);
        int delay = 0;
        PptxNode cond = ctn.path("stCondLst", "cond");
        if (cond != null) {
            delay = (int) Math.max(0, Math.min(60000, cond.num("delay", 0)));
        }
        int sub = (int) ctn.num("presetSubtype", 0);
        String dir = sub == 8 ? Transition.FROM_LEFT : sub == 2 ? Transition.FROM_RIGHT
                : sub == 1 ? Transition.FROM_TOP : Transition.FROM_BOTTOM;
        String delivery = Build.ALL_AT_ONCE;
        PptxNode it = ctn.path("iterate");
        if (it != null) {
            String type = it.attr("type");
            if ("wd".equals(type)) {
                delivery = Build.BY_WORD;
            } else if ("lt".equals(type)) {
                // a letter build of the appear effect is what a typewriter is written as
                delivery = preset == 1 ? Build.TYPEWRITER : Build.BY_LETTER;
            }
        }
        return new Build(elementId, kind, effect, trigger, duration, delay, dir, 0, 0, 0,
                delivery);
    }

    // whether an element still has several builds of one kind by paragraph: paragraphs
    // PowerPoint starts each on a click of its own
    private static boolean clickParagraphs(List<Build> in, Build b) {
        int n = 0;
        for (Build o : in) {
            if (o.elementId.equals(b.elementId) && o.kind.equals(b.kind)
                    && Build.BY_PARAGRAPH.equals(o.delivery)) {
                n++;
            }
        }
        return n > 1;
    }

    // PowerPoint builds a text box by paragraph through p:bldP build="p", with one effect per
    // paragraph aimed at a p:txEl range; those collapse into the first, delivered by paragraph
    private static List<Build> byParagraph(PptxNode timing, Context c, List<Build> in) {
        PptxNode list = timing.find("bldLst");
        List<String> paras = new ArrayList<String>();
        for (int i = 0; list != null && i < list.children.size(); i++) {
            PptxNode bp = list.children.get(i);
            String id = c.spids.get(bp.attr("spid"));
            if ("bldP".equals(bp.name) && "p".equals(bp.attr("build")) && id != null) {
                paras.add(id);
            }
        }
        if (paras.isEmpty()) {
            return in;
        }
        List<Build> out = new ArrayList<Build>();
        for (Build b : in) {
            if (!paras.contains(b.elementId) || Build.EMPHASIS.equals(b.kind)) {
                out.add(b);
                continue;
            }
            Build last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.elementId.equals(b.elementId) && last.kind.equals(b.kind)
                    && Build.BY_PARAGRAPH.equals(last.delivery)
                    && !Build.ON_CLICK.equals(b.trigger)) {
                // a later paragraph: its time adds to the one build
                out.set(out.size() - 1, last.withDuration(last.duration + b.delay + b.duration));
                continue;
            }
            out.add(b.withDelivery(Build.BY_PARAGRAPH));
        }
        // a paragraph started by a click of its own stays a plain build of the box: only
        // merged paragraphs (or one effect on the whole box, as written here) mean delivery
        // by paragraph
        List<Build> kept = new ArrayList<Build>();
        for (Build b : out) {
            boolean split = Build.BY_PARAGRAPH.equals(b.delivery) && clickParagraphs(out, b);
            kept.add(split ? b.withDelivery(Build.ALL_AT_ONCE) : b);
        }
        return kept;
    }
}
