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

import com.codename1.components.MediaPlayer;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.PhraseDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.speech.Voice;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// A recorded lesson: the creator's video, streamed from the server (which
/// answers byte ranges, so the player can seek), and the key phrases under it
/// to hear again.
final class VideoLesson {
    private VideoLesson() {
    }

    static void show(final CourseDto course, final LessonDto lesson, final Form previous) {
        final long started = System.currentTimeMillis();
        final Form form = Lessons.form("VideoLesson");
        Kit.Bar bar = new Kit.Bar("LnBar", 0);
        bar.setPreferredW(CN.convertToPixels(40));
        form.add(BorderLayout.NORTH, Lessons.top(form, lesson, bar, previous));
        Container body = Lessons.column();
        final MediaPlayer player = new MediaPlayer();
        player.setUIID("LnVideo");
        player.setName("video");
        player.setLoop(false);
        // The learner opened the lesson to watch it: it starts at once.
        player.setAutoplay(true);
        player.setPreferredH(CN.getDisplayWidth() * 9 / 16);
        if (lesson.videoUrl() != null && lesson.videoUrl().length() > 0) {
            player.setDataSource(Api.absolute(lesson.videoUrl()));
        }
        Container video = new Container(new BorderLayout());
        video.setUIID("LnVideo");
        video.add(BorderLayout.CENTER, player);
        body.add(video);
        body.add(Ui.text(lesson.title(), "LnHello"));
        body.add(Ui.text(lesson.summary(), "LnHelloSub"));
        if (lesson.phrases() != null && !lesson.phrases().isEmpty()) {
            body.add(new Label(Lang.tr("KEY PHRASES"), "LnPrompt"));
            for (final PhraseDto p : lesson.phrases()) {
                Container row = new Container(new BorderLayout());
                row.setUIID("LnStepCard");
                Container words = new Container(BoxLayout.y());
                words.add(Ui.text(p.text(), "LnStepTitle"));
                words.add(Ui.text(p.translation(), "LnStepMeta"));
                row.add(BorderLayout.CENTER, words);
                if (Voice.canSpeak()) {
                    Button hear = new Button("", "LnListen");
                    FontImage.setMaterialIcon(hear, FontImage.MATERIAL_VOLUME_UP, 3.6f);
                    hear.addActionListener(e -> Voice.speak(p.text(), course.language(), false));
                    row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(hear));
                }
                body.add(row);
            }
        }
        form.add(BorderLayout.CENTER, body);
        Container foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        foot.add(Ui.primary(Lang.tr("I've watched it"), "watched", e -> {
            if (player.getMedia() != null) {
                player.getMedia().pause();
            }
            Lessons.finish(form, course, lesson, 100,
                    (int) ((System.currentTimeMillis() - started) / 1000), 0, previous);
        }));
        form.add(BorderLayout.SOUTH, foot);
        form.show();
    }
}
