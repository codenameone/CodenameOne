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
package com.codenameone.examples.lingo.studio;

import com.codename1.appkit.Net;
import com.codename1.appkit.Skeleton;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.CourseDetailDto;
import com.codenameone.examples.lingo.api.CourseDraftDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.learn.Kit;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// Making a course: its details first, then its lessons one by one, then
/// publishing it. A draft is seen by nobody but its creator.
final class CourseEditor {
    static final String[] LANGUAGES = {"es-ES", "fr-FR", "de-DE", "it-IT", "pt-BR", "ja-JP"};
    static final String[] LEVELS = {"A1", "A2", "B1", "B2", "C1"};
    static final String[] PRICES = {"0", "299", "499", "999"};
    static final String[] ACCENTS = {"indigo", "coral", "teal", "amber", "rose", "sky"};

    private CourseEditor() {
    }

    static void create(final Form previous) {
        final Form form = Ui.form(Lang.tr("New course"), "NewCourse");
        Ui.back(form, previous);
        Container page = Ui.page();
        final TextField title = Ui.field(page, Lang.tr("Title"), "course-title",
                Lang.tr("Spanish for the market"));
        final TextArea summary = Ui.field(page, Lang.tr("What learners will be able to do"),
                "course-summary", Lang.tr("Order, haggle and chat with stallholders"));
        final String[] chosen = {LANGUAGES[0], LEVELS[0], PRICES[0], ACCENTS[0]};
        page.add(new Label(Lang.tr("Language"), "LnLabel"));
        String[] names = new String[LANGUAGES.length];
        for (int iter = 0; iter < names.length; iter++) {
            names[iter] = com.codenameone.examples.lingo.api.Languages.name(LANGUAGES[iter]);
        }
        page.add(Ui.choice("course-language", names, LANGUAGES, chosen[0], v -> chosen[0] = v, 3));
        page.add(new Label(Lang.tr("Level"), "LnLabel"));
        page.add(Ui.choice("course-level", LEVELS, LEVELS, chosen[1], v -> chosen[1] = v));
        page.add(new Label(Lang.tr("Price"), "LnLabel"));
        String[] prices = new String[PRICES.length];
        for (int iter = 0; iter < prices.length; iter++) {
            prices[iter] = Kit.money(Integer.parseInt(PRICES[iter]));
        }
        page.add(Ui.choice("course-price", prices, PRICES, chosen[2], v -> chosen[2] = v));
        page.add(Ui.text(Lang.tr("You keep 70% of every sale."), "LnFieldHint"));
        page.add(new Label(Lang.tr("Colour"), "LnLabel"));
        Container colours = new Container(BoxLayout.x());
        final Label[] swatches = new Label[ACCENTS.length];
        for (int iter = 0; iter < ACCENTS.length; iter++) {
            final String accent = ACCENTS[iter];
            final Label swatch = new Label(iter == 0 ? "\u2713" : " ", Kit.cover(accent));
            swatches[iter] = swatch;
            Container hit = BorderLayout.center(swatch);
            Ui.tap(hit, "accent-" + accent, e -> {
                chosen[3] = accent;
                for (int j = 0; j < swatches.length; j++) {
                    swatches[j].setText(ACCENTS[j].equals(accent) ? "\u2713" : " ");
                }
                colours.revalidate();
            });
            colours.add(hit);
        }
        page.add(colours);
        page.add(Ui.primary(Lang.tr("Create course"), "save-course", e -> {
            if (title.getText().trim().length() < 3) {
                Ui.say(Lang.tr("Give the course a title"));
                return;
            }
            Api.studio().createCourse(new CourseDraftDto(title.getText().trim(), chosen[0],
                    chosen[1], summary.getText().trim(), Integer.parseInt(chosen[2]), chosen[3]),
                    Net.to(course -> edit(course.id(), StudioHome.home()), Ui::fail));
        }));
        form.add(BorderLayout.CENTER, page);
        form.show();
    }

    static void edit(final String courseId, final Form previous) {
        final Form form = Ui.form(Lang.tr("Course"), "EditCourse");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, () -> StudioHome.back());
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setUIID("LnCanvas");
        page.add(new Skeleton(4, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        Api.learn().course(courseId, Net.to(detail -> fill(form, page, detail),
                Ui.failed(page, null)));
    }

    private static void fill(final Form form, Container page, final CourseDetailDto detail) {
        page.removeAll();
        Container card = new Container(BoxLayout.y());
        card.setUIID("LnCourseCard");
        card.add(Kit.coverOf(detail.course()));
        Container body = new Container(BoxLayout.y());
        body.setUIID("LnCourseBody");
        body.add(Ui.text(detail.course().title(), "LnCourseTitle"));
        body.add(Ui.text(detail.course().summary(), "LnCourseMeta"));
        body.add(new Label((detail.course().published() ? Lang.tr("Published")
                : Lang.tr("Draft")) + Ui.DOT + Kit.money(detail.course().priceCents()),
                detail.course().published() ? "LnKindTag" : "LnDraftTag"));
        card.add(body);
        Container wrap = new Container(BoxLayout.y());
        wrap.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        wrap.getAllStyles().setPadding(4, 4, 12, 12);
        wrap.add(card);
        page.add(wrap);
        page.add(com.codenameone.examples.lingo.learn.Kit.section("Lessons", "Add",
                () -> LessonEditor.show(detail.course(), form)));
        if (detail.lessons().isEmpty()) {
            page.add(Ui.empty(FontImage.MATERIAL_PLAYLIST_ADD, Lang.tr("No lessons yet"),
                    Lang.tr("Add a video, phrases to practise or a conversation scene.")));
        }
        int n = 1;
        for (LessonDto l : detail.lessons()) {
            Container row = Ui.row(icon(l.kind()), n++ + ". " + l.title(),
                    Ui.duration(l.minutes()) + Ui.DOT + l.summary(), null);
            row.setUIID("LnStepCard");
            page.add(row);
        }
        Container foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        foot.add(Ui.secondary(Lang.tr("Add a lesson"), "add-lesson",
                e -> LessonEditor.show(detail.course(), form)));
        if (!detail.course().published()) {
            foot.add(Ui.primary(Lang.tr("Publish"), "publish", e ->
                    Api.studio().publish(detail.course().id(), Net.to(c -> {
                        Ui.say(Lang.tr("Your course is live"));
                        StudioHome.back();
                    }, Ui::fail))));
        }
        com.codename1.ui.Component old = ((BorderLayout) form.getContentPane().getLayout())
                .getSouth();
        if (old != null) {
            old.remove();
        }
        form.add(BorderLayout.SOUTH, foot);
        form.revalidate();
    }

    static char icon(String kind) {
        if ("video".equals(kind)) {
            return FontImage.MATERIAL_SMART_DISPLAY;
        }
        if ("conversation".equals(kind)) {
            return FontImage.MATERIAL_FORUM;
        }
        return FontImage.MATERIAL_RECORD_VOICE_OVER;
    }
}
