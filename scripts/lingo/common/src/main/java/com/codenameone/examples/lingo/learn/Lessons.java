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
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.AttemptDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.speech.Voice;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// Starts a lesson of any kind, and finishes it: the score goes to the
/// server, which answers with the experience, the streak and any badges,
/// and the reward screen shows them.
public final class Lessons {
    private Lessons() {
    }

    public static void start(CourseDto course, LessonDto lesson, Form previous) {
        if ("conversation".equals(lesson.kind())) {
            ConversationLesson.show(course, lesson, previous);
        } else if ("video".equals(lesson.kind())) {
            VideoLesson.show(course, lesson, previous);
        } else {
            PhraseLesson.show(course, lesson, previous);
        }
    }

    /// The lesson is over with `score` (0 to 100) after `seconds`, having
    /// spoken `spoken` times.
    static void finish(final Form lessonForm, final CourseDto course, final LessonDto lesson,
            int score, int seconds, int spoken, final Form previous) {
        Voice.stop();
        com.codenameone.examples.lingo.Telemetry.lessonDone(lesson.kind(), score);
        Api.learn().attempt(lesson.id(), new AttemptDto(score, seconds, spoken),
                Net.to(progress -> RewardForm.show(course, lesson, score, progress, previous),
                        Ui::fail));
    }

    /// The bar across the top of a lesson: close, progress, and what the
    /// lesson is worth.
    static Container top(final Form form, LessonDto lesson, Kit.Bar bar, final Form previous) {
        Container top = new Container(new BorderLayout());
        top.setUIID("LnLessonTop");
        top.setSafeArea(true);
        Button close = new Button("", "LnClose");
        close.setName("close-lesson");
        FontImage.setMaterialIcon(close, FontImage.MATERIAL_CLOSE, 4.4f);
        close.addActionListener(e -> {
            Voice.stop();
            previous.showBack();
        });
        form.getToolbar().hideToolbar();
        form.setBackCommand(com.codename1.ui.Command.create("", null, e -> {
            Voice.stop();
            previous.showBack();
        }));
        top.add(BorderLayout.WEST, close);
        top.add(BorderLayout.CENTER, BorderLayout.centerAbsolute(bar));
        Label xp = Kit.pill(FontImage.MATERIAL_BOLT, "+" + lesson.xp(), "LnXpChip");
        top.add(BorderLayout.EAST, xp);
        return top;
    }

    static Form form(String name) {
        Form form = Ui.form("", name);
        // The column inside carries the padding; the form and its content
        // pane only the colour, or the margins add up three times over.
        form.setUIID("LnLessonForm");
        form.getContentPane().setUIID("LnLessonForm");
        form.getToolbar().hideToolbar();
        return form;
    }

    static Container column() {
        Container c = new Container(BoxLayout.y());
        c.setScrollableY(true);
        c.setScrollVisible(false);
        c.setUIID("LnLessonBody");
        return c;
    }
}
