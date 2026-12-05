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

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.examples.lingo.ai.TutorEngine;
import com.codenameone.examples.lingo.ai.Tutors;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.TutorTurnDto;
import com.codenameone.examples.lingo.speech.Voice;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// A role-play with the AI tutor: a scene, then turns. The learner speaks
/// (or types), the tutor answers aloud in the lesson's language and, when
/// the learner slipped, adds a correction under its reply.
///
/// Who answers is [Tutors]' choice -- the phone's own model, the one the app
/// downloaded, the cloud (only when the learner allowed it) or a scripted
/// partner -- and the screen says which, so nobody wonders where their voice
/// went.
final class ConversationLesson {
    /// The learner's turns that make a lesson.
    static final int TURNS = 4;

    private final CourseDto course;
    private final LessonDto lesson;
    private final Form previous;
    private final List<TutorTurnDto> turns = new ArrayList<TutorTurnDto>();
    private final long started = System.currentTimeMillis();
    private final TutorEngine engine = Tutors.engine();
    private int said;
    private int fixes;
    private boolean waiting;

    private Form form;
    private Kit.Bar bar;
    private Container thread;
    private Container foot;
    private Label typing;

    private ConversationLesson(CourseDto course, LessonDto lesson, Form previous) {
        this.course = course;
        this.lesson = lesson;
        this.previous = previous;
    }

    static void show(CourseDto course, LessonDto lesson, Form previous) {
        new ConversationLesson(course, lesson, previous).build();
    }

    private void build() {
        form = Lessons.form("ConversationLesson");
        form.setUIID("LnThread");
        form.getContentPane().setUIID("LnThread");
        bar = new Kit.Bar("LnBar", 0);
        bar.setPreferredW(CN.convertToPixels(40));
        form.add(BorderLayout.NORTH, Lessons.top(form, lesson, bar, previous));
        thread = new Container(BoxLayout.y());
        thread.setUIID("LnThread");
        thread.setScrollableY(true);
        thread.setScrollVisible(false);
        thread.setName("thread");
        Container engineRow = new Container(new FlowLayout(Component.CENTER));
        Label who = Kit.pill(engineIcon(), Lang.tr(Tutors.describe(engine.kind())), "LnEngine");
        who.setName("engine");
        engineRow.add(who);
        thread.add(engineRow);
        Container scene = new Container(BoxLayout.y());
        scene.setUIID("LnScene");
        scene.add(new Label(lesson.title(), "LnStepTitle"));
        scene.add(Ui.text(lesson.scenario() == null || lesson.scenario().length() == 0
                ? lesson.summary() : lesson.scenario(), "LnCourseMeta"));
        thread.add(scene);
        if (Tutors.canDownload() && !Tutors.downloading()) {
            Container offer = Ui.row(FontImage.MATERIAL_DOWNLOAD_FOR_OFFLINE,
                    Lang.tr("Get the offline AI tutor"),
                    Lang.tr("Runs on this phone. Free, private, 470 MB."), null);
            Ui.tap(offer, "offer-model", e -> TutorForm.show(form));
            offer.setUIID("LnScene");
            thread.add(offer);
        }
        typing = new Label(Lang.tr("Typing..."), "LnTyping");
        form.add(BorderLayout.CENTER, thread);
        foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        form.add(BorderLayout.SOUTH, foot);
        form.show();
        ask();
    }

    private char engineIcon() {
        String kind = engine.kind();
        if (Tutors.CLOUD.equals(kind)) {
            return FontImage.MATERIAL_CLOUD;
        }
        if (Tutors.SCRIPTED.equals(kind)) {
            return FontImage.MATERIAL_CHAT;
        }
        return FontImage.MATERIAL_PHONE_IPHONE;
    }

    /// The tutor's turn.
    private void ask() {
        waiting = true;
        thread.add(typing);
        compose();
        form.revalidate();
        thread.scrollComponentToVisible(typing);
        com.codenameone.examples.lingo.Telemetry.tutorTurn(engine.kind());
        engine.reply(course.language(), course.level(), lesson.scenario(), turns,
                new TutorEngine.Reply() {
                    @Override
                    public void said(String text, String correction) {
                        waiting = false;
                        typing.remove();
                        if (correction != null && correction.length() > 0) {
                            fixes++;
                            com.codename1.components.SpanLabel fix = Ui.text(
                                    Lang.tr("Better: {0}", correction), "LnFix");
                            fix.setName("fix");
                            thread.add(fix);
                        }
                        turns.add(new TutorTurnDto("assistant", text));
                        thread.add(bubble(text, false));
                        Voice.speak(text, course.language(), false);
                        compose();
                        form.revalidate();
                        // After the layout that gives the wrapped bubble its
                        // height, or the scroll stops short of its last line.
                        com.codename1.ui.CN.callSerially(() -> {
                            thread.revalidate();
                            thread.scrollComponentToVisible(
                                    thread.getComponentAt(thread.getComponentCount() - 1));
                        });
                    }

                    @Override
                    public void failed(String why) {
                        waiting = false;
                        typing.remove();
                        Ui.say(why);
                        compose();
                        form.revalidate();
                    }
                });
    }

    private Container bubble(final String text, boolean mine) {
        Container b = new Container(new BorderLayout());
        b.setUIID(mine ? "LnBubbleMe" : "LnBubbleTutor");
        b.setName(mine ? "said" : "tutor-said");
        b.add(BorderLayout.CENTER, Ui.text(text, mine ? "LnBubbleTextMe" : "LnBubbleText"));
        if (!mine && Voice.canSpeak()) {
            Button again = new Button("", "LnBubbleSpeak");
            FontImage.setMaterialIcon(again, FontImage.MATERIAL_VOLUME_UP, 3.6f);
            again.addActionListener(e -> Voice.speak(text, course.language(), false));
            b.add(BorderLayout.EAST, BorderLayout.north(again));
        }
        return b;
    }

    /// The learner's turn: the microphone, or a field where there is none,
    /// and the way out once enough was said.
    private void compose() {
        foot.removeAll();
        if (said >= TURNS && !waiting) {
            foot.add(Ui.primary(Lang.tr("Finish conversation"), "finish", e -> finish()));
            foot.add(Ui.link(Lang.tr("Keep talking"), "more", e -> {
                said = -100;
                compose();
                form.revalidate();
            }));
            return;
        }
        Container row = new Container(new BorderLayout());
        final TextField field = new TextField("", Lang.tr("Reply in {0}",
                com.codenameone.examples.lingo.api.Languages.name(course.language())));
        field.setUIID("LnTypeField");
        field.setName("reply");
        field.setEnabled(!waiting);
        row.add(BorderLayout.CENTER, field);
        final Button send = new Button("", "LnMic");
        send.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        send.getAllStyles().setPadding(3, 3, 3, 3);
        send.getAllStyles().setMargin(0, 0, 4, 0);
        send.setEnabled(!waiting);
        row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(send));
        if (Voice.canListen()) {
            send.setName("mic");
            FontImage.setMaterialIcon(send, FontImage.MATERIAL_MIC, 4.4f);
            send.addActionListener(e -> {
                if (field.getText().trim().length() > 0) {
                    say(field.getText());
                    return;
                }
                send.setUIID("LnMicLive");
                Voice.listen(course.language(), new Voice.Heard() {
                    @Override
                    public void partial(String text) {
                        field.setText(text);
                    }

                    @Override
                    public void heard(String text, float confidence, String[] alternatives) {
                        say(text);
                    }

                    @Override
                    public void nothing(String why) {
                        send.setUIID("LnMic");
                        Ui.say(why);
                    }
                });
            });
        } else {
            send.setName("send");
            FontImage.setMaterialIcon(send, FontImage.MATERIAL_SEND, 4.4f);
            send.addActionListener(e -> say(field.getText()));
        }
        field.setDoneListener(e -> say(field.getText()));
        foot.add(row);
        if (said > 0 && said < TURNS) {
            bar.setValue(said / (float) TURNS);
        }
    }

    private void say(String text) {
        if (waiting || text == null || text.trim().length() == 0) {
            return;
        }
        said++;
        bar.setValue(Math.min(1f, Math.max(0, said) / (float) TURNS));
        turns.add(new TutorTurnDto("user", text.trim()));
        thread.add(bubble(text.trim(), true));
        ask();
    }

    private void finish() {
        int learner = 0;
        for (TutorTurnDto t : turns) {
            if ("user".equals(t.role())) {
                learner++;
            }
        }
        int score = Math.max(50, 100 - fixes * 100 / Math.max(1, learner) / 2);
        Lessons.finish(form, course, lesson, score,
                (int) ((System.currentTimeMillis() - started) / 1000), learner, previous);
    }
}
