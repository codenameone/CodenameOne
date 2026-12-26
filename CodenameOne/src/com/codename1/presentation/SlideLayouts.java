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

import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;

import java.util.ArrayList;
import java.util.List;

/// How a slide follows its layout. A layout is a `Slide` whose `layout` is its name and whose
/// placeholders are shapes with a role (`ShapeElement.placeholder`); its other elements are
/// artwork shown behind every slide that uses it. A slide holds copies of
/// what it takes from its layout -- the background, the layout's artwork, the frames of its
/// placeholders -- so every renderer, exporter and writer sees an ordinary slide. A change to
/// the layout is pushed into the slides that use it in the same edit: a placeholder the slide
/// still has where the layout had it moves with the layout, one the slide moved stays put.
final class SlideLayouts {
    /// The id prefix of an element a slide copied from its layout's artwork, which the next
    /// change to the layout replaces.
    static final String ART = "lart";

    private SlideLayouts() {
    }

    static Slide byName(List<Slide> layouts, String name) {
        if (name == null) {
            return null;
        }
        for (Slide l : layouts) {
            if (name.equals(l.layout)) {
                return l;
            }
        }
        return null;
    }

    private static SlideElement role(Slide layout, String role) {
        if (layout == null) {
            return null;
        }
        for (SlideElement e : layout.elements) {
            if (role.equals(roleOf(e))) {
                return e;
            }
        }
        return null;
    }

    static String roleOf(SlideElement e) {
        return e instanceof ShapeElement ? ((ShapeElement) e).placeholder : null;
    }

    private static boolean sameFrame(SlideElement a, SlideElement b) {
        return Float.floatToIntBits(a.x) == Float.floatToIntBits(b.x)
                && Float.floatToIntBits(a.y) == Float.floatToIntBits(b.y)
                && Float.floatToIntBits(a.width) == Float.floatToIntBits(b.width)
                && Float.floatToIntBits(a.height) == Float.floatToIntBits(b.height);
    }

    /// The slide following `now` in place of `before` (null when the slide is newly given
    /// the layout, which then moves every placeholder to the layout's frame).
    ///
    /// `next` holds the next id number and is advanced for every element copied in.
    static Slide follow(Slide slide, Slide before, Slide now, long[] next) {
        Fill bg = slide.background;
        if (before == null || bg.equals(before.background) || bg.equals(Fill.NO_FILL)) {
            bg = now.background;
        }
        List<SlideElement> out = new ArrayList<SlideElement>();
        for (SlideElement a : now.elements) {
            if (roleOf(a) == null) {
                out.add(a.withId(ART + next[0]++));
            }
        }
        for (SlideElement e : slide.elements) {
            String r = roleOf(e);
            if (e.id.startsWith(ART)) {
                continue;
            }
            if (r != null) {
                SlideElement to = role(now, r);
                SlideElement from = role(before, r);
                if (to != null && (before == null || from == null || sameFrame(e, from))) {
                    e = e.withTransform(to.x, to.y, to.width, to.height, e.rotation, e.flipH,
                            e.flipV);
                }
                if (to != null) {
                    e = carryText(e, from, to);
                }
            }
            out.add(e);
        }
        if (before == null) {
            // a slide given a layout gets the placeholders it lacks, as Keynote does
            for (SlideElement a : now.elements) {
                String r = roleOf(a);
                if (r != null && role(slide, r) == null) {
                    out.add(a.withId("e" + next[0]++));
                }
            }
        }
        return slide.withLayout(now.layout).withBackground(bg).withElements(out);
    }

    // the first paragraph of a placeholder, whose alignment and first run set the text style
    // the layout gives that role
    private static Paragraph firstParagraph(SlideElement e) {
        TextFrame f = e instanceof ShapeElement ? ((ShapeElement) e).text : null;
        if (f == null) {
            return null;
        }
        for (Block b : f.blocks) {
            if (b instanceof Paragraph) {
                return (Paragraph) b;
            }
        }
        return null;
    }

    private static TextStyle firstStyle(Paragraph p) {
        if (p == null) {
            return null;
        }
        for (int i = 0; i < p.text.runCount(); i++) {
            if (p.text.runObject(i) == null) {
                return p.text.runStyle(i);
            }
        }
        return null;
    }

    private static boolean same(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    /// The slide's placeholder with the text style of the layout's `to` -- font, size, colour
    /// and alignment -- in every place the slide did not override the style of `from`, the
    /// layout's placeholder before the change (null when the slide is newly given the
    /// layout: then only text still in the default style takes the layout's).
    static SlideElement carryText(SlideElement e, SlideElement from, SlideElement to) {
        Paragraph toP = firstParagraph(to);
        final TextStyle now = firstStyle(toP);
        if (!(e instanceof ShapeElement) || ((ShapeElement) e).text == null || toP == null) {
            return e;
        }
        Paragraph fromP = from == null ? null : firstParagraph(from);
        TextStyle was = from == null ? TextStyle.DEFAULT : firstStyle(fromP);
        final TextStyle old = was == null ? TextStyle.DEFAULT : was;
        String oldAlign = fromP == null ? null : fromP.align;
        ShapeElement sh = (ShapeElement) e;
        List<Block> out = new ArrayList<Block>();
        boolean changed = false;
        for (Block b : sh.text.blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                Paragraph q = p;
                if (same(p.align, oldAlign) && !same(p.align, toP.align)) {
                    q = q.withAlign(toP.align);
                }
                if (now != null && q.text.length() > 0) {
                    RichText t = q.text.restyle(0, q.text.length(), new RichText.StyleMapper() {
                        @Override
                        public TextStyle map(TextStyle s) {
                            TextStyle r = s;
                            if (same(s.font, old.font)) {
                                r = r.withFont(now.font);
                            }
                            if (Float.floatToIntBits(s.size) == Float.floatToIntBits(old.size)) {
                                r = r.withSize(now.size);
                            }
                            if (s.color == old.color) {
                                r = r.withColor(now.color);
                            }
                            return r;
                        }
                    });
                    if (!t.equals(q.text)) {
                        q = q.withText(t);
                    }
                }
                changed |= q != p; //NOPMD CompareObjectsWithEquals - whether the paragraph was replaced
                b = q;
            }
            out.add(b);
        }
        return changed ? sh.withText(sh.text.withBlocks(out)) : e;
    }
}
