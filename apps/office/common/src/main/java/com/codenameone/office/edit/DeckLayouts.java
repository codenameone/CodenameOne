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

import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlideView;
import com.codename1.ui.FontImage;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// Slide layouts (Keynote's master slides): make one from the slide, apply one, push the
/// slide's look back into its layout so every slide on it follows, and rename, duplicate or
/// delete one. Each is one undoable edit of the whole deck (`Presentation.withLayoutChanged`).
final class DeckLayouts {
    private static final String TAB = "Design";
    private static final String GROUP = "Layouts";
    private static final String NO_LAYOUT = "This slide has no layout";

    private final SlideView view;
    private final PresentationModel model;

    private DeckLayouts(SlideView view, PresentationModel model) {
        this.view = view;
        this.model = model;
    }

    static void register(CommandSet set, SlideView view, PresentationModel model) {
        new DeckLayouts(view, model).add(set);
    }

    private Slide slide() {
        int i = view.getSlideIndex();
        List<Slide> s = model.getPresentation().getSlides();
        return i >= 0 && i < s.size() ? s.get(i) : null;
    }

    private Slide own() {
        Slide s = slide();
        return s == null ? null : model.getPresentation().getLayout(s.layout);
    }

    private void add(CommandSet set) {
        OfficeCommand.Check onLayout = () -> own() != null;
        set.add(new OfficeCommand("layout.newFromSlide", TAB, GROUP, "New layout from slide",
                FontImage.MATERIAL_DASHBOARD_CUSTOMIZE, a -> ask("New layout", "Layout name",
                        "Layout " + (model.getPresentation().getLayouts().size() + 1), this::newLayout))
                .enabledWhen(() -> slide() != null, "No slide").arg("the layout's name", this::newLayout)
                .keywords("master slide template"));
        set.add(new OfficeCommand("layout.apply", TAB, GROUP, "Apply layout", FontImage.MATERIAL_DASHBOARD,
                a -> ask("Apply layout", "Layout name", names(), this::apply))
                .enabledWhen(() -> slide() != null && !model.getPresentation().getLayouts().isEmpty(),
                        "The deck has no layouts")
                .arg("a layout name", this::apply).keywords("master slide"));
        set.add(new OfficeCommand("layout.updateFromSlide", TAB, GROUP, "Update layout from slide",
                FontImage.MATERIAL_SYNC, a -> update()).enabledWhen(onLayout, NO_LAYOUT)
                .keywords("master redefine"));
        set.add(new OfficeCommand("layout.rename", TAB, GROUP, "Rename layout",
                FontImage.MATERIAL_DRIVE_FILE_RENAME_OUTLINE, a -> ask("Rename layout", "Layout name",
                        own() == null ? "" : own().layout, this::rename))
                .enabledWhen(onLayout, NO_LAYOUT).arg("the new name", this::rename));
        set.add(new OfficeCommand("layout.duplicate", TAB, GROUP, "Duplicate layout",
                FontImage.MATERIAL_CONTENT_COPY, a -> duplicate()).enabledWhen(onLayout, NO_LAYOUT));
        set.add(new OfficeCommand("view.editLayouts", "View", "Show", "Edit Slide Layouts",
                FontImage.MATERIAL_DASHBOARD_CUSTOMIZE, a -> {
                    DeckLayoutMode m = DeckLayoutMode.current(view);
                    if (m != null) {
                        m.done();
                    } else {
                        DeckLayoutMode.open(view, model, null);
                    }
                }).on(() -> DeckLayoutMode.current(view) != null).keywords("master layouts template"));
        set.add(new OfficeCommand("layout.delete", TAB, GROUP, "Delete layout", FontImage.MATERIAL_DELETE,
                a -> delete()).enabledWhen(onLayout, NO_LAYOUT));
    }

    private interface Named {
        String run(String name);
    }

    private static void ask(String title, String prompt, String initial, Named then) {
        String v = Ask.value(title, prompt, initial);
        if (v != null) {
            String err = then.run(v);
            if (err != null) {
                Ask.tell(title, err);
            }
        }
    }

    private String names() {
        StringBuilder b = new StringBuilder();
        for (Slide l : model.getPresentation().getLayouts()) {
            if (b.length() > 0) {
                b.append(", ");
            }
            b.append(l.layout);
        }
        return b.toString();
    }

    // the slide's elements as a layout's: fresh ids, the slide's own artwork copies kept as art
    private static List<SlideElement> copy(List<SlideElement> from, long[] next) {
        List<SlideElement> out = new ArrayList<SlideElement>();
        for (SlideElement e : from) {
            out.add(e.withId("e" + next[0]++));
        }
        return out;
    }

    private String newLayout(String name) {
        String n = name == null ? "" : name.trim();
        Presentation p = model.getPresentation();
        if (n.length() == 0) {
            return "A layout needs a name";
        }
        if (p.getLayout(n) != null) {
            return "There is already a layout named " + n;
        }
        Slide s = slide();
        long[] next = {p.nextId};
        Slide l = new Slide("l" + next[0]++, n, s.background, copy(s.elements, next), null, null,
                null, false);
        p = p.withNextId(next[0]).withLayoutChanged(p.getLayouts().size(), l);
        // the slide itself now uses the layout; its elements stay its own
        p = p.withSlide(view.getSlideIndex(), p.getSlides().get(view.getSlideIndex()).withLayout(n));
        model.setPresentation(p);
        return null;
    }

    private String apply(String name) {
        Presentation p = model.getPresentation();
        String n = name == null ? "" : name.trim();
        if (p.getLayout(n) == null) {
            return "No layout is named " + n;
        }
        model.setPresentation(p.withLayoutApplied(view.getSlideIndex(), n));
        return null;
    }

    // the slide's background and placeholder frames become its layout's, and every other
    // slide on that layout follows
    private void update() {
        Presentation p = model.getPresentation();
        Slide l = own();
        Slide s = slide();
        List<SlideElement> els = new ArrayList<SlideElement>();
        for (SlideElement e : l.elements) {
            String role = e instanceof ShapeElement ? ((ShapeElement) e).placeholder : null;
            SlideElement on = role == null ? null : placeholder(s, role);
            els.add(on == null ? e : e.withBounds(on.x, on.y, on.width, on.height));
        }
        model.setPresentation(p.withLayoutChanged(p.getLayouts().indexOf(l),
                l.withElements(els).withBackground(s.background)));
    }

    private static SlideElement placeholder(Slide s, String role) {
        for (SlideElement e : s.elements) {
            if (e instanceof ShapeElement && role.equals(((ShapeElement) e).placeholder)) {
                return e;
            }
        }
        return null;
    }

    private String rename(String name) {
        Presentation p = model.getPresentation();
        String n = name == null ? "" : name.trim();
        Slide l = own();
        if (l == null) {
            return NO_LAYOUT;
        }
        if (n.length() == 0 || p.getLayout(n) != null) {
            return n.length() == 0 ? "A layout needs a name" : "There is already a layout named " + n;
        }
        model.setPresentation(p.withLayoutChanged(p.getLayouts().indexOf(l), l.withLayout(n)));
        return null;
    }

    private void duplicate() {
        Presentation p = model.getPresentation();
        Slide l = own();
        String n = l.layout + " copy";
        for (int i = 2; p.getLayout(n) != null; i++) {
            n = l.layout + " copy " + i;
        }
        long[] next = {p.nextId};
        Slide c = new Slide("l" + next[0]++, n, l.background, copy(l.elements, next), null, null,
                null, false);
        model.setPresentation(p.withNextId(next[0]).withLayoutChanged(p.getLayouts().size(), c));
        // as in Keynote, the copy is shown selected among the layouts, ready to change
        DeckLayoutMode.open(view, model, c.id);
    }

    private void delete() {
        Presentation p = model.getPresentation();
        model.setPresentation(p.withLayoutChanged(p.getLayouts().indexOf(own()), null));
    }
}
