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
import com.codename1.io.gzip.GZIPInputStream;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import com.codename1.xml.Element;
import com.codename1.xml.XMLParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads a Keynote '09 package: one XML document, `index.apxl` (or its gzipped form), with
/// the pictures, movies and sounds it names beside it. The slides' title and body text, text
/// boxes, pictures, movies and sounds are read, groups flattened into the slide; styles are
/// not, so text takes a plain default look.
final class Keynote09Reader {
    private static final int MAX_SLIDES = 5000;
    private static final int MAX_DEPTH = 32;
    private static final float TEXT_SIZE = 24;

    private final Map<String, byte[]> parts;
    private final String base;
    private final List<String> warnings = new ArrayList<String>();
    private final Map<String, Picture> clips = new HashMap<String, Picture>();
    // elements by sfa:ID, gathered on the first sfa:IDREF that needs one
    private Map<String, Element> ids;
    private Element document;
    private int counter;

    // the clips left in the package file; empty when it was read from a stream
    private Map<String, ClipSource> media;

    private Keynote09Reader(Map<String, byte[]> parts, String base) {
        this.parts = parts;
        this.base = base;
    }

    /// Reads the package whose document is the part `index`.
    static Presentation read(Map<String, byte[]> parts, String index, Map<String, ClipSource> media)
            throws IOException {
        int slash = index.lastIndexOf('/');
        Keynote09Reader r = new Keynote09Reader(parts, slash < 0 ? "" : index.substring(0, slash + 1));
        r.media = media;
        InputStream in = new ByteArrayInputStream(parts.get(index));
        if (index.endsWith(".gz")) {
            in = new GZIPInputStream(in);
        }
        XMLParser p = new XMLParser();
        p.setIncludeWhitespacesBetweenTags(false);
        Element root = p.parse(new InputStreamReader(in, "UTF-8"));
        if (root == null) {
            throw new IOException("Damaged Keynote 09 document");
        }
        return r.build(root);
    }

    private String nextId(String prefix) {
        counter++;
        return prefix + counter;
    }

    private void warn(String w) {
        if (!warnings.contains(w)) {
            warnings.add(w);
        }
    }

    private Presentation build(Element root) {
        document = root;
        float width = Presentation.WIDE_WIDTH;
        float height = Presentation.WIDE_HEIGHT;
        Element size = child(root, "key:size");
        if (size != null) {
            width = number(size.getAttribute("sfa:w"), width);
            height = number(size.getAttribute("sfa:h"), height);
        }
        List<Slide> slides = new ArrayList<Slide>();
        Element list = child(root, "key:slide-list");
        if (list != null) {
            for (int i = 0; i < list.getNumChildren() && slides.size() < MAX_SLIDES; i++) {
                Element s = list.getChildAt(i);
                if ("key:slide".equals(s.getTagName())) {
                    slides.add(slide(s));
                }
            }
        }
        if (slides.isEmpty()) {
            slides.add(new Slide(nextId("s")));
        }
        return new Presentation(width, height, slides, null, null, counter + 1L,
                warnings.isEmpty() ? null : warnings);
    }

    private Slide slide(Element s) {
        List<SlideElement> elements = new ArrayList<SlideElement>();
        Element page = child(s, "key:page");
        Element layers = page == null ? null : child(page, "sf:layers");
        if (layers != null) {
            for (int i = 0; i < layers.getNumChildren(); i++) {
                Element d = child(layers.getChildAt(i), "sf:drawables");
                if (d != null) {
                    drawables(d, elements, 0);
                }
            }
        }
        placeholder(child(s, "key:title-placeholder"), ShapeElement.TITLE, elements);
        placeholder(child(s, "key:body-placeholder"), ShapeElement.BODY, elements);
        boolean hidden = "true".equals(s.getAttribute("key:hidden"));
        return new Slide(nextId("s"), null, null, elements, null, null, null, hidden);
    }

    private void placeholder(Element p, String role, List<SlideElement> out) {
        if (p == null || "false".equals(p.getAttribute("sf:visible"))
                || "false".equals(p.getAttribute("key:visible"))) {
            return;
        }
        SlideElement e = shape(p, role);
        if (e != null) {
            out.add(e);
        }
    }

    private void drawables(Element parent, List<SlideElement> out, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        for (int i = 0; i < parent.getNumChildren(); i++) {
            Element d = parent.getChildAt(i);
            String t = d.getTagName();
            SlideElement e = null;
            if ("sf:group".equals(t)) {
                drawables(d, out, depth + 1);
            } else if ("sf:media".equals(t)) {
                e = media(d);
            } else if ("sf:shape".equals(t)) {
                e = shape(d, null);
            } else if (t != null && !"sf:geometry".equals(t) && !"sf:style".equals(t)
                    && !"sf:wrap".equals(t) && !d.isTextElement()) {
                warn("Keynote 09 " + t + " is not supported and was skipped");
            }
            if (e != null) {
                out.add(e);
            }
        }
    }

    // x, y, width, height and rotation from an sf:geometry child
    private static float[] geometry(Element e) {
        float[] g = {0, 0, 100, 100, 0};
        Element geo = child(e, "sf:geometry");
        if (geo == null) {
            return g;
        }
        g[4] = number(geo.getAttribute("sf:angle"), 0);
        Element pos = child(geo, "sf:position");
        if (pos != null) {
            g[0] = number(pos.getAttribute("sfa:x"), 0);
            g[1] = number(pos.getAttribute("sfa:y"), 0);
        }
        Element sz = child(geo, "sf:size");
        if (sz != null) {
            g[2] = Math.max(1, number(sz.getAttribute("sfa:w"), 100));
            g[3] = Math.max(1, number(sz.getAttribute("sfa:h"), 100));
        }
        return g;
    }

    private SlideElement shape(Element e, String role) {
        Element body = descendant(e, "sf:text-body", 0);
        List<Block> blocks = new ArrayList<Block>();
        if (body != null) {
            List<Element> ps = new ArrayList<Element>();
            collect(body, "sf:p", ps, 0);
            TextStyle st = TextStyle.DEFAULT.withSize(TEXT_SIZE);
            for (Element p : ps) {
                StringBuilder sb = new StringBuilder();
                text(p, sb, 0);
                blocks.add(new Paragraph(nextId("p"), new RichText.Builder().append(sb.toString(), st).build()));
            }
        }
        if (blocks.isEmpty() && role != null) {
            return null;
        }
        float[] g = geometry(e);
        return new ShapeElement(nextId("e"), null, "rect", g[0], g[1], g[2], g[3], g[4], false, false,
                null, null, blocks.isEmpty() ? null : new TextFrame(blocks), role, null);
    }

    private static void text(Element e, StringBuilder sb, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        for (int i = 0; i < e.getNumChildren(); i++) {
            Element c = e.getChildAt(i);
            if (c.isTextElement()) {
                sb.append(c.getText());
            } else if ("sf:br".equals(c.getTagName()) || "sf:lnbr".equals(c.getTagName())) {
                sb.append('\n');
            } else if ("sf:tab".equals(c.getTagName())) {
                sb.append('\t');
            } else {
                text(c, sb, depth + 1);
            }
        }
    }

    /// An sf:media: a picture (sf:image-media) or a movie or sound (sf:movie-media), whose
    /// file is the sf:path of its sf:main-movie and whose poster is its sf:poster-image.
    private SlideElement media(Element m) {
        Element content = child(m, "sf:content");
        if (content == null) {
            return null;
        }
        float[] g = geometry(m);
        String id = nextId("e");
        Element movie = child(content, "sf:movie-media");
        if (movie != null) {
            Element main = descendant(movie, "sf:main-movie", 0);
            String clipName = main == null ? null : part(main.getAttribute("sf:path"));
            if (clipName == null) {
                warn("A movie's file is missing from the Keynote 09 package");
                return null;
            }
            Element posterImage = child(movie, "sf:poster-image");
            Element posterData = posterImage == null ? null : descendant(posterImage, "sf:data", 0);
            String posterName = posterData == null ? null : part(posterData.getAttribute("sf:path"));
            Picture pic = posterName == null
                    ? new Picture(id + "p", OdpReader.placeholderPng(), "image/png", 1, 1, null)
                    : new Picture(id + "p", parts.get(posterName), KeynoteReader.mime(posterName), g[2], g[3], null);
            Picture clip = clips.get(clipName);
            if (clip == null) {
                clip = KeynoteReader.clip(parts, media, id + "m", clipName, KeynoteReader.mediaMime(clipName),
                        g[2], g[3]);
                clips.put(clipName, clip);
            }
            String looping = movie.getAttribute("sf:looping");
            boolean loop = looping != null && !"no".equals(looping) && !"none".equals(looping)
                    && !"0".equals(looping) && !"false".equals(looping);
            return new PictureElement(id, null, pic, g[0], g[1], g[2], g[3], g[4], false, false,
                    0, 0, 0, 0, null).withMedia(clip).withPlayback(0, 0, loop);
        }
        Element image = child(content, "sf:image-media");
        if (image == null) {
            return null;
        }
        Element unfiltered = descendant(image, "sf:unfiltered", 0);
        if (unfiltered == null) {
            // a picture placed more than once keeps its file in the first placement's
            // sf:unfiltered; later ones point at it with an sf:unfiltered-ref
            Element ref = descendant(image, "sf:unfiltered-ref", 0);
            unfiltered = ref == null ? null : byId(ref.getAttribute("sfa:IDREF"));
        }
        Element data = descendant(unfiltered != null ? unfiltered : image, "sf:data", 0);
        String name = data == null ? null : part(data.getAttribute("sf:path"));
        if (name == null) {
            warn("A picture's file is missing from the Keynote 09 package");
            return null;
        }
        Picture pic = new Picture(id + "p", parts.get(name), KeynoteReader.mime(name), g[2], g[3], null);
        return new PictureElement(id, null, pic, g[0], g[1], g[2], g[3], g[4], false, false,
                0, 0, 0, 0, null);
    }

    // the part a document path names: beside the document, or anywhere under that name
    private String part(String path) {
        if (path == null || path.length() == 0) {
            return null;
        }
        if (parts.containsKey(base + path)) {
            return base + path;
        }
        String tail = "/" + path;
        for (String k : parts.keySet()) {
            if (k.endsWith(tail) || k.equals(path)) {
                return k;
            }
        }
        return null;
    }

    private static Element child(Element e, String tag) {
        for (int i = 0; i < e.getNumChildren(); i++) {
            Element c = e.getChildAt(i);
            if (tag.equals(c.getTagName())) {
                return c;
            }
        }
        return null;
    }

    // the element an sfa:IDREF names, or null
    private Element byId(String id) {
        if (id == null || document == null) {
            return null;
        }
        if (ids == null) {
            ids = new HashMap<String, Element>();
            index(document, 0);
        }
        return ids.get(id);
    }

    private void index(Element e, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        String id = e.getAttribute("sfa:ID");
        if (id != null && !ids.containsKey(id)) {
            ids.put(id, e);
        }
        for (int i = 0; i < e.getNumChildren(); i++) {
            index(e.getChildAt(i), depth + 1);
        }
    }

    private static Element descendant(Element e, String tag, int depth) {
        if (depth > MAX_DEPTH) {
            return null;
        }
        for (int i = 0; i < e.getNumChildren(); i++) {
            Element c = e.getChildAt(i);
            if (tag.equals(c.getTagName())) {
                return c;
            }
            Element d = descendant(c, tag, depth + 1);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    private static void collect(Element e, String tag, List<Element> out, int depth) {
        if (depth > MAX_DEPTH) {
            return;
        }
        for (int i = 0; i < e.getNumChildren(); i++) {
            Element c = e.getChildAt(i);
            if (tag.equals(c.getTagName())) {
                out.add(c);
            } else {
                collect(c, tag, out, depth + 1);
            }
        }
    }

    private static float number(String s, float def) {
        if (s == null || s.length() == 0) {
            return def;
        }
        try {
            float f = Float.parseFloat(s);
            return Float.isNaN(f) || Float.isInfinite(f) || Math.abs(f) > 100000 ? def : f;
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
