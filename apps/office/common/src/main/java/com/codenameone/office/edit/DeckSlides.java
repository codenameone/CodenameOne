/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.office.edit;

import com.codename1.presentation.ChartElement;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.presentation.TextFrame;
import com.codename1.ui.Component;
import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The commands that shape whole slides: a layout for the current slide, the slide master's
/// background and transition across the deck, and a chart.
final class DeckSlides {
    /// The layouts offered, in the order a presentation program lists them.
    static final String[] LAYOUTS = {"Title Slide", "Title and Content", "Section Header", "Two Content",
        "Title Only", "Blank"};
    private static final String[] CHART_LABELS = {"Column", "Bar", "Line", "Area", "Pie", "Doughnut"};
    private static final String[] CHART_KINDS = {ChartElement.COLUMN, ChartElement.BAR, ChartElement.LINE,
        ChartElement.AREA, ChartElement.PIE, ChartElement.DOUGHNUT};
    private final SlideView view;
    private final PresentationModel model;

    private DeckSlides(SlideView view, PresentationModel model) {
        this.view = view;
        this.model = model;
    }

    /// Adds the commands to a set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the deck's commands
    /// - `view`: the deck's view
    /// - `model`: the deck
    static void register(CommandSet set, SlideView view, PresentationModel model) {
        new DeckSlides(view, model).add(set);
    }

    private void add(CommandSet set) {
        set.add(new OfficeCommand("slide.layout", "Slides", "Slides", "Layout", FontImage.MATERIAL_DASHBOARD,
                a -> pick(a, "Layout", LAYOUTS, this::layout)).arg("a layout such as Title and Content",
                this::layout).keywords("placeholder arrangement"));
        set.add(new OfficeCommand("slide.master", "Design", "Slide", "Apply to all slides",
                FontImage.MATERIAL_AUTO_AWESOME_MOSAIC, a -> master()).keywords("master background transition all")
                .enabledWhen(() -> model.getSlideCount() > 1, "The deck has one slide"));
        set.add(new OfficeCommand("insert.chart", "Insert", "Illustrations", "Chart", FontImage.MATERIAL_INSERT_CHART,
                a -> pick(a, "Chart", CHART_LABELS, this::chart)).arg("a chart kind such as Column or Pie",
                this::chart).keywords("graph plot"));
    }

    private interface Choice {
        String run(String label);
    }

    private static void pick(Component anchor, String title, String[] labels, Choice c) {
        Runnable[] acts = new Runnable[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final String l = labels[i];
            acts[i] = () -> {
                String problem = c.run(l);
                if (problem != null) {
                    Ask.tell(title, problem);
                }
            };
        }
        Ask.choose(anchor, title, labels, -1, acts);
    }

    private static int index(String[] labels, String v) {
        String s = v == null ? "" : v.trim();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equalsIgnoreCase(s)) {
                return i;
            }
        }
        return -1;
    }

    private Slide current() {
        return model.getPresentation().slides.get(view.getSlideIndex());
    }

    // a placeholder slot: role and box as fractions of the slide, text size, centered
    private static final class Slot {
        final String role;
        final float x;
        final float y;
        final float w;
        final float h;
        final float size;
        final boolean center;

        Slot(String role, float x, float y, float w, float h, float size, boolean center) {
            this.role = role;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.size = size;
            this.center = center;
        }
    }

    private static Slot[] slots(int layout) {
        Slot title = new Slot(ShapeElement.TITLE, 0.06f, 0.05f, 0.88f, 0.15f, 32, false);
        switch (layout) {
            case 0:
                return new Slot[] {new Slot(ShapeElement.TITLE, 0.1f, 0.3f, 0.8f, 0.2f, 40, true),
                    new Slot(ShapeElement.SUBTITLE, 0.15f, 0.55f, 0.7f, 0.12f, 22, true)};
            case 1:
                return new Slot[] {title, new Slot(ShapeElement.BODY, 0.06f, 0.24f, 0.88f, 0.68f, 20, false)};
            case 2:
                return new Slot[] {new Slot(ShapeElement.TITLE, 0.08f, 0.4f, 0.84f, 0.18f, 36, false),
                    new Slot(ShapeElement.SUBTITLE, 0.08f, 0.6f, 0.84f, 0.1f, 20, false)};
            case 3:
                return new Slot[] {title, new Slot(ShapeElement.BODY, 0.06f, 0.24f, 0.43f, 0.68f, 20, false),
                    new Slot(ShapeElement.BODY, 0.51f, 0.24f, 0.43f, 0.68f, 20, false)};
            case 4:
                return new Slot[] {title};
            default:
                return new Slot[0];
        }
    }

    // Applies a layout: each of its placeholders takes the slide's first unused placeholder of
    // that role, moved into place, or a new empty one; a placeholder the layout has no room for
    // is kept when it holds text and dropped when empty. Other elements stay where they are.
    private String layout(String name) {
        int li = index(LAYOUTS, name);
        if (li < 0) {
            return "No layout is called " + name;
        }
        Slide s = current();
        float sw = model.getPresentation().width;
        float sh = model.getPresentation().height;
        List<SlideElement> els = new ArrayList<SlideElement>(s.elements);
        boolean[] used = new boolean[els.size()];
        List<SlideElement> added = new ArrayList<SlideElement>();
        for (Slot slot : slots(li)) {
            float x = slot.x * sw;
            float y = slot.y * sh;
            float w = slot.w * sw;
            float h = slot.h * sh;
            int found = -1;
            for (int i = 0; i < els.size() && found < 0; i++) {
                SlideElement e = els.get(i);
                if (!used[i] && e instanceof ShapeElement && same(slot.role, ((ShapeElement) e).placeholder)) {
                    found = i;
                }
            }
            if (found >= 0) {
                used[found] = true;
                SlideElement e = els.get(found);
                els.set(found, e.withTransform(x, y, w, h, 0, false, false));
            } else {
                TextStyle st = TextStyle.DEFAULT.withFont("Sans").withSize(slot.size)
                        .withBold(ShapeElement.TITLE.equals(slot.role));
                added.add(ShapeElement.textBox(model.newId('e'), x, y, w, h,
                        TextFrame.of(model.newId('p') + "_", "", st, slot.center ? "center" : null))
                        .withPlaceholder(slot.role));
            }
        }
        List<SlideElement> out = new ArrayList<SlideElement>();
        for (int i = 0; i < els.size(); i++) {
            SlideElement e = els.get(i);
            boolean placeholder = e instanceof ShapeElement && ((ShapeElement) e).placeholder != null;
            if (used[i] || !placeholder || e.plainText().trim().length() > 0) {
                out.add(e);
            }
        }
        out.addAll(added);
        model.setSlide(view.getSlideIndex(), s.withElements(out).withLayout(LAYOUTS[li]));
        return null;
    }

    private static boolean same(String role, String placeholder) {
        if (placeholder == null) {
            return false;
        }
        if (role.equals(placeholder)) {
            return true;
        }
        // a centered title is still the title
        return ShapeElement.TITLE.equals(role) && "ctrTitle".equals(placeholder);
    }

    // the slide master's part every slide shares: this slide's background and transition
    private void master() {
        Slide from = current();
        List<Slide> slides = model.getPresentation().slides;
        model.beginGroup();
        try {
            for (int i = 0; i < slides.size(); i++) {
                if (i != view.getSlideIndex()) {
                    model.setSlide(i, model.getPresentation().slides.get(i).withBackground(from.background)
                            .withTransition(from.transition));
                }
            }
        } finally {
            model.endGroup();
        }
    }

    private String chart(String kind) {
        int k = index(CHART_LABELS, kind);
        if (k < 0) {
            k = index(CHART_KINDS, kind);
        }
        if (k < 0) {
            return "No chart kind is called " + kind;
        }
        float sw = model.getPresentation().width;
        float sh = model.getPresentation().height;
        float w = sw * 0.6f;
        float h = sh * 0.6f;
        ChartElement c = new ChartElement(model.newId('e'), CHART_KINDS[k], (sw - w) / 2, (sh - h) / 2, w, h,
                new String[] {"Q1", "Q2", "Q3", "Q4"}, new String[] {"Series 1", "Series 2"},
                new double[][] {{4.3, 2.5, 3.5, 4.5}, {2.4, 4.4, 1.8, 2.8}});
        model.addElement(view.getSlideIndex(), c);
        view.setSelection(c.id);
        return null;
    }
}
