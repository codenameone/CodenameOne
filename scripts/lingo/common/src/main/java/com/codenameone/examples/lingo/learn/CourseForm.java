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
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.UIManager;
import com.codenameone.examples.lingo.api.CourseDetailDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.Languages;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// A course: its coloured header, then its lessons as a path -- done ones
/// ticked, the next one outlined, the rest locked until it is done.
public final class CourseForm {
    private CourseForm() {
    }

    /// Opens the course's next lesson straight away: the home screen's
    /// "Practice now".
    public static void continueCourse(String courseId, final Form previous) {
        Api.learn().course(courseId, Net.to(detail -> {
            LessonDto next = next(detail);
            if (next == null) {
                show(courseId, previous);
            } else {
                Lessons.start(detail.course(), next, previous);
            }
        }, Ui::fail));
    }

    public static void show(final String courseId, final Form previous) {
        final Form form = Ui.form("", "Course");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container page = new Container(BoxLayout.y());
        page.setScrollableY(true);
        page.setScrollVisible(false);
        page.setUIID("LnCanvas");
        page.add(new Skeleton(5, "LnSkeleton"));
        form.add(BorderLayout.CENTER, page);
        form.show();
        load(form, page, courseId, previous);
    }

    private static void load(final Form form, final Container page, final String courseId,
            final Form previous) {
        Api.learn().course(courseId, Net.to(detail -> fill(form, page, detail, previous),
                Ui.failed(page, () -> load(form, page, courseId, previous))));
    }

    private static void fill(final Form form, final Container page, final CourseDetailDto detail,
            final Form previous) {
        final CourseDto course = detail.course();
        page.removeAll();
        int accent = UIManager.getInstance().getComponentStyle(Kit.cover(course.accent()))
                .getBgColor();
        form.getToolbar().getAllStyles().setBgColor(accent);
        form.getToolbar().getAllStyles().setBgTransparency(255);
        Container head = new Container(BoxLayout.y());
        head.setUIID("LnCourseHead");
        head.getAllStyles().setBgColor(accent);
        Container tags = new Container(BoxLayout.x());
        tags.add(new Label(Languages.name(course.language()) + Ui.DOT + course.level(),
                "LnCoverTag"));
        head.add(tags);
        head.add(Ui.text(course.title(), "LnCourseHeadTitle"));
        head.add(Ui.text(course.summary(), "LnCourseHeadText"));
        String by = "ai".equals(course.kind()) ? Lang.tr("Led by the AI tutor")
                : Lang.tr("by {0}", course.creatorName());
        head.add(new Label(by + Ui.DOT + Lang.tr("{0} lessons", "" + course.lessons()) + Ui.DOT
                + Ui.duration(course.minutes()), "LnCourseHeadMeta"));
        if (course.enrolled() && course.lessons() > 0) {
            Kit.Bar bar = new Kit.Bar("LnBarGold", course.completedLessons()
                    / (float) course.lessons());
            head.add(bar);
        }
        page.add(head);

        LessonDto next = next(detail);
        page.add(Kit.section("Lessons", null, null));
        int position = 1;
        for (final LessonDto lesson : detail.lessons()) {
            page.add(step(form, course, lesson, lesson == next, position++,
                    course.enrolled() || course.owned()));
        }
        if (!"ai".equals(course.kind())) {
            page.add(Kit.section("Community", null, null));
            Container actions = new Container(BoxLayout.y());
            actions.add(Ui.row(FontImage.MATERIAL_FORUM, Lang.tr("Questions and answers"),
                    Lang.tr("Ask the creator and other learners"), null));
            Ui.tap((Container) actions.getComponentAt(0), "qa", e -> QaForm.show(course, form));
            if (!course.owned() && course.creator() != null && course.creator().length() > 0) {
                actions.add(Ui.row(FontImage.MATERIAL_VOLUNTEER_ACTIVISM,
                        Lang.tr("Tip {0}", course.creatorName()),
                        Lang.tr("Say thanks with $2. All of it goes to them."), null));
                Ui.tap((Container) actions.getComponentAt(1), "tip", e -> Checkout.show("tip",
                        course.id(), 200, Lang.tr("A tip for {0}", course.creatorName()),
                        course.title(), r -> Ui.say(Lang.tr("Thank you for supporting {0}",
                                course.creatorName()))));
            }
            Container wrap = new Container(BoxLayout.y());
            wrap.setUIID("LnBlock");
            wrap.add(actions);
            page.add(wrap);
        }
        Component spacer = new Label(" ");
        spacer.setPreferredH(CN.convertToPixels(4));
        page.add(spacer);

        Container foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        Button action;
        if (course.enrolled() || course.owned()) {
            if (next == null) {
                action = Ui.primary(Lang.tr("Practise again"), "start", e -> Lessons.start(course,
                        detail.lessons().get(0), form));
            } else {
                action = Ui.primary(next.position() == 1 && course.completedLessons() == 0
                        ? Lang.tr("Start course") : Lang.tr("Continue: {0}", next.title()),
                        "start", null);
                final LessonDto go = next;
                action.addActionListener(e -> Lessons.start(course, go, form));
            }
        } else if (course.priceCents() > 0) {
            action = Ui.primary(Lang.tr("Buy for {0}", Kit.money(course.priceCents())), "buy",
                    e -> Checkout.show("course", course.id(), course.priceCents(), course.title(),
                            Lang.tr("Lifetime access, by {0}", course.creatorName()),
                            r -> show(course.id(), previous)));
        } else {
            action = Ui.primary(Lang.tr("Enrol for free"), "enroll", null);
            action.addActionListener(e -> Api.learn().enroll(course.id(), Net.to(c -> {
                Ui.say(Lang.tr("You're enrolled. Let's start!"));
                show(course.id(), previous);
            }, Ui::fail)));
        }
        foot.add(action);
        if (form.getContentPane().getComponentCount() > 1) {
            Component old = ((BorderLayout) form.getContentPane().getLayout()).getSouth();
            if (old != null) {
                old.remove();
            }
        }
        form.add(BorderLayout.SOUTH, foot);
        form.revalidate();
    }

    private static Container step(final Form form, final CourseDto course, final LessonDto lesson,
            boolean isNext, int position, boolean open) {
        Container row = new Container(new BorderLayout());
        row.setUIID("LnStep");
        row.setName("lesson-" + lesson.id());
        Label node;
        if (lesson.completed()) {
            node = Kit.glyph(FontImage.MATERIAL_CHECK, "LnStepNodeDone", 3.4f);
        } else if (lesson.locked() || !open) {
            node = Kit.glyph(FontImage.MATERIAL_LOCK, "LnStepNodeLocked", 3.4f);
        } else {
            node = Kit.glyph(icon(lesson.kind()), "LnStepNode", 3.4f);
        }
        row.add(BorderLayout.WEST, BorderLayout.centerAbsolute(node));
        Container card = new Container(new BorderLayout());
        card.setUIID(isNext && open ? "LnStepCardNext" : "LnStepCard");
        Container words = new Container(BoxLayout.y());
        words.add(Ui.text(lesson.title(), "LnStepTitle"));
        // A done lesson shows its best score instead of what it takes, so the
        // line stays one line.
        String meta = kindName(lesson.kind()) + Ui.DOT
                + (lesson.completed() && lesson.bestScore() > 0
                ? Lang.tr("best {0}%", "" + lesson.bestScore())
                : Ui.duration(lesson.minutes()) + Ui.DOT + "+" + lesson.xp() + " XP");
        words.add(Ui.text(meta, "LnStepMeta"));
        card.add(BorderLayout.CENTER, words);
        if (isNext && open) {
            card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(
                    Kit.glyph(FontImage.MATERIAL_PLAY_CIRCLE, "LnSectionLink", 5.4f)));
        }
        row.add(BorderLayout.CENTER, card);
        if (open && !lesson.locked()) {
            Ui.tap(row, "open-" + lesson.id(), e -> Lessons.start(course, lesson, form));
        }
        return row;
    }

    static LessonDto next(CourseDetailDto detail) {
        for (LessonDto lesson : detail.lessons()) {
            if (!lesson.completed()) {
                return lesson;
            }
        }
        return null;
    }

    static char icon(String kind) {
        if ("conversation".equals(kind)) {
            return FontImage.MATERIAL_FORUM;
        }
        if ("video".equals(kind)) {
            return FontImage.MATERIAL_PLAY_ARROW;
        }
        return FontImage.MATERIAL_RECORD_VOICE_OVER;
    }

    static String kindName(String kind) {
        if ("conversation".equals(kind)) {
            return Lang.tr("Conversation");
        }
        if ("video".equals(kind)) {
            return Lang.tr("Video");
        }
        return Lang.tr("Pronunciation");
    }
}
