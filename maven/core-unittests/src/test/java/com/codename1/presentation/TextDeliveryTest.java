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

import com.codename1.junit.UITestBase;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Text delivered a paragraph, a word or a letter at a time, and typed: what a slide show
/// paints part way, and that each delivery survives a PPTX round trip.
class TextDeliveryTest extends UITestBase {
    private static final String TEXT = "Alpha beta gamma\nDelta epsilon";

    private static ShapeElement box() {
        return new ShapeElement("t", "rect", 60, 60, 600, 300, Fill.NO_FILL, LineStyle.NONE,
                TextFrame.of("tp", TEXT, TextStyle.DEFAULT, Paragraph.LEFT));
    }

    private static Slide slide(Build b) {
        List<SlideElement> e = new ArrayList<SlideElement>();
        e.add(box());
        List<Build> one = new ArrayList<Build>();
        one.add(b);
        return new Slide("s", null, Fill.NO_FILL, e, null, Transition.DEFAULT, one, false);
    }

    private static Build in(String delivery) {
        return new Build("t", Build.ENTRANCE, Build.FADE, Build.ON_CLICK, 1000, 0, null, 0, 0, 0,
                delivery);
    }

    private static SlideRenderer.ElementState at(Build b, float f) {
        return SlideAnimation.states(slide(b), 1, Math.round(b.duration * f)).get("t");
    }

    // the characters painted at a given point of a build
    private static String shown(Build b, float f) {
        SlideRenderer r = new SlideRenderer();
        TextBoxLayout tl = SlideRenderer.textLayout(box(), r.getMeasurer(),
                new java.util.HashMap<Object, Object>());
        List<LayoutItem> items = tl.layout.getPage(0).getItems();
        SlideRenderer.ElementState st = at(b, f);
        if (st.textReveal < 1) {
            items = SlideRenderer.revealed(items, st.textDelivery, st.textReveal);
        }
        StringBuilder sb = new StringBuilder();
        for (LayoutItem it : items) {
            if (it.kind == LayoutItem.TEXT && it.text != null) {
                sb.append(it.text);
            }
        }
        return sb.toString().trim();
    }

    @Test
    void wholeElementIsUnchanged() {
        SlideRenderer.ElementState s = at(in(Build.ALL_AT_ONCE), 0.5f);
        assertEquals(1, s.textReveal, 1e-6);
        assertTrue(s.alpha < 1, "an ordinary fade still fades");
    }

    @Test
    void paragraphsArriveWhole() {
        assertEquals("", shown(in(Build.BY_PARAGRAPH), 0));
        String half = shown(in(Build.BY_PARAGRAPH), 0.6f);
        assertTrue(half.startsWith("Alpha") && half.endsWith("gamma"), half);
        assertTrue(shown(in(Build.BY_PARAGRAPH), 1).endsWith("epsilon"));
        assertEquals(1, at(in(Build.BY_PARAGRAPH), 0.6f).alpha, 1e-6,
                "the text arrives; the box does not fade");
    }

    @Test
    void wordsArriveWhole() {
        String s = shown(in(Build.BY_WORD), 0.5f);
        assertTrue(s.endsWith("beta") || s.endsWith("gamma") || s.endsWith("Delta"), s);
        assertTrue(s.length() < TEXT.length() - 4, s);
    }

    @Test
    void lettersAndTypewriter() {
        String l = shown(in(Build.BY_LETTER), 0.2f);
        assertTrue(l.length() > 0 && l.length() < 8, l);
        // a typewriter keeps an even pace: half the time is half the letters
        String t = shown(in(Build.TYPEWRITER), 0.5f);
        int letters = TEXT.length() - 4;
        int n = 0;
        for (int i = 0; i < t.length(); i++) {
            n += t.charAt(i) > ' ' ? 1 : 0;
        }
        assertTrue(Math.abs(n - letters / 2) <= 1, t);
    }

    @Test
    void exitTakesTheTextAway() {
        Build out = new Build("t", Build.EXIT, Build.FADE, Build.ON_CLICK, 1000, 0, null, 0, 0,
                0, Build.BY_WORD);
        assertTrue(at(out, 0.5f).textReveal < 1);
        assertTrue(at(out, 1).hidden);
    }

    @Test
    void deliveriesRoundTripThroughPptx() throws Exception {
        String[] all = {Build.BY_PARAGRAPH, Build.BY_WORD, Build.BY_LETTER, Build.TYPEWRITER,
            Build.ALL_AT_ONCE};
        for (String d : all) {
            Build b = in(d);
            if (Build.TYPEWRITER.equals(d)) {
                b = b.withEffect(Build.APPEAR);
            }
            List<Slide> slides = new ArrayList<Slide>();
            slides.add(slide(b));
            Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                    slides, Theme.DEFAULT, "Deck", 100, null);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            PptxWriter.write(p, bo, false);
            Presentation back = PptxReader.read(new ByteArrayInputStream(bo.toByteArray()));
            List<Build> read = back.slides.get(0).builds;
            assertEquals(1, read.size(), d);
            assertEquals(d, read.get(0).delivery, d);
            assertEquals(b.effect, read.get(0).effect, d);
        }
    }

    @Test
    void shadingUnderDeliveredTextStays() {
        ShapeElement s = new ShapeElement("t", "rect", 60, 60, 600, 300, Fill.NO_FILL,
                LineStyle.NONE, TextFrame.of("tp", TEXT,
                        TextStyle.DEFAULT.withBackground(0xffff00).withUnderline(true),
                        Paragraph.LEFT));
        SlideRenderer r = new SlideRenderer();
        List<LayoutItem> items = SlideRenderer.textLayout(s, r.getMeasurer(),
                new java.util.HashMap<Object, Object>()).layout.getPage(0).getItems();
        int all = 0;
        for (LayoutItem it : items) {
            if (it.kind == LayoutItem.FILL || it.kind == LayoutItem.LINE) {
                all++;
            }
        }
        assertTrue(all > 0, "the layout shades and underlines the text");
        int kept = 0;
        float right = 0;
        float fillRight = 0;
        for (LayoutItem it : SlideRenderer.revealed(items, Build.BY_WORD, 0.3f)) {
            if (it.kind == LayoutItem.FILL || it.kind == LayoutItem.LINE) {
                kept++;
                fillRight = Math.max(fillRight, it.x + it.width);
            } else if (it.kind == LayoutItem.TEXT) {
                right = Math.max(right, it.x + it.width);
            }
        }
        assertTrue(kept > 0, "revealed words keep their shading and underline");
        assertTrue(fillRight <= right + 0.5f, "and only under what has arrived");
    }

    @Test
    void eachWordArrivesWithTheEffect() {
        final List<Float> alphas = new ArrayList<Float>();
        final List<String> texts = new ArrayList<String>();
        final float[] alpha = {1};
        final SlideRenderer r = new SlideRenderer();
        SlidePainter p = (SlidePainter) java.lang.reflect.Proxy.newProxyInstance(
                SlidePainter.class.getClassLoader(), new Class<?>[] {SlidePainter.class},
                new java.lang.reflect.InvocationHandler() {
                    public Object invoke(Object o, java.lang.reflect.Method m, Object[] a) {
                        String n = m.getName();
                        if ("measurer".equals(n)) {
                            return r.getMeasurer();
                        }
                        if ("push".equals(n)) {
                            alpha[0] = ((Float) a[6]).floatValue();
                        } else if ("pop".equals(n)) {
                            alpha[0] = 1;
                        } else if ("text".equals(n)) {
                            StringBuilder sb = new StringBuilder();
                            for (Object it : (List<?>) a[0]) {
                                LayoutItem li = (LayoutItem) it;
                                if (li.kind == LayoutItem.TEXT && li.text != null) {
                                    sb.append(li.text);
                                }
                            }
                            alphas.add(Float.valueOf(alpha[0]));
                            texts.add(sb.toString().trim());
                        }
                        return null;
                    }
                });
        // five words, half way through the third one's arrival
        Build b = in(Build.BY_WORD);
        java.util.Map<String, SlideRenderer.ElementState> states =
                new java.util.HashMap<String, SlideRenderer.ElementState>();
        SlideRenderer.ElementState st = new SlideRenderer.ElementState();
        st.textReveal = 2.5f / 5;
        st.textDelivery = b.delivery;
        st.textEffect = Build.FADE;
        states.put("t", st);
        SlideRenderer.element(p, box(), states, new java.util.HashMap<Object, Object>());
        assertEquals(2, texts.size(), texts.toString());
        assertEquals("Alpha beta", texts.get(0));
        assertEquals("gamma", texts.get(1));
        assertEquals(0.5f, alphas.get(1).floatValue(), 0.01f, "the arriving word is half in");
        assertEquals(Build.FADE, at(b, 0.5f).textEffect, "the build's effect reaches the text");
    }
}
