/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.lingo.learn;

import com.codename1.appkit.Net;
import com.codename1.appkit.Skeleton;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.List;

/// Every published course, AI-led and community-made, filtered by a row of
/// chips.
final class CatalogTab {
    private static final String[] FILTERS = {"all", "mine", "ai", "community"};
    private static final String[] NAMES = {"All", "My courses", "AI tutor", "Community"};
    private static String filter = "all";

    private CatalogTab() {
    }

    static Container build(final Form home) {
        final Container page = new Container(BoxLayout.y());
        page.setUIID("LnCanvas");
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setSafeArea(true);
        page.setName("catalog");
        page.add(new Label(Lang.tr("Courses"), "LnScreenTitle"));
        page.add(Ui.text(Lang.tr("Practise with the AI tutor, or learn from people who teach."),
                "LnScreenText"));
        final Container chips = new Container(BoxLayout.x());
        chips.setUIID("LnScrollX");
        chips.setScrollableX(true);
        chips.setScrollVisible(false);
        page.add(chips);
        final Container grid = new Container(new GridLayout(2));
        grid.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        grid.getAllStyles().setPadding(0, 8, 8, 8);
        page.add(grid);
        grid.add(new Skeleton(2, "LnSkeleton"));
        final Runnable[] show = new Runnable[1];
        show[0] = () -> {
            chips.removeAll();
            for (int iter = 0; iter < FILTERS.length; iter++) {
                final String f = FILTERS[iter];
                Button chip = new Button(Lang.tr(NAMES[iter]),
                        f.equals(filter) ? "LnKindTag" : "LnEngine");
                chip.setName("filter-" + f);
                chip.addActionListener(e -> {
                    filter = f;
                    show[0].run();
                });
                chips.add(chip);
            }
            grid.removeAll();
            int count = 0;
            for (final CourseDto c : LearnHome.courses) {
                if (matches(c)) {
                    grid.add(Kit.courseCard(c, 0, () -> CourseForm.show(c.id(), home)));
                    count++;
                }
            }
            if (count == 0) {
                grid.setLayout(BoxLayout.y());
                grid.add(Ui.empty(com.codename1.ui.FontImage.MATERIAL_SCHOOL,
                        Lang.tr("Nothing here yet"),
                        Lang.tr("Enrol in a course and it shows up here.")));
            } else {
                grid.setLayout(new GridLayout(2));
            }
            page.revalidate();
        };
        Api.learn().courses(Net.to((List<CourseDto> list) -> {
            LearnHome.courses = list;
            show[0].run();
        }, Ui.failed(grid, null)));
        return page;
    }

    private static boolean matches(CourseDto c) {
        if ("mine".equals(filter)) {
            return c.enrolled() || c.owned();
        }
        if ("ai".equals(filter)) {
            return "ai".equals(c.kind());
        }
        if ("community".equals(filter)) {
            return !"ai".equals(c.kind());
        }
        return true;
    }
}
