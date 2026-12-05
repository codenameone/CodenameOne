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
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.PhraseDto;
import com.codenameone.examples.lingo.speech.PronunciationScorer;
import com.codenameone.examples.lingo.speech.Voice;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.List;

/// The pronunciation drill: hear a phrase, say it, see which words landed.
///
/// The device's recognizer turns the learner's voice into words, and
/// [PronunciationScorer] holds them against the phrase word by word. A word
/// heard right is green, one nearly right amber, one missed red -- so the
/// learner knows what to work on, not just a number. Where the device cannot
/// listen, the learner types the phrase instead and the drill checks the
/// spelling.
final class PhraseLesson {
    private final CourseDto course;
    private final LessonDto lesson;
    private final Form previous;
    private final List<PhraseDto> phrases;
    private final int[] best;
    private final long started = System.currentTimeMillis();
    private int index;
    private int spoken;
    private boolean listening;

    private Form form;
    private Kit.Bar bar;
    private Container body;
    private Container foot;
    private Container heardBox;
    private Container verdictBox;

    private PhraseLesson(CourseDto course, LessonDto lesson, Form previous) {
        this.course = course;
        this.lesson = lesson;
        this.previous = previous;
        this.phrases = lesson.phrases();
        this.best = new int[Math.max(1, phrases == null ? 0 : phrases.size())];
    }

    static void show(CourseDto course, LessonDto lesson, Form previous) {
        if (lesson.phrases() == null || lesson.phrases().isEmpty()) {
            Ui.say(Lang.tr("This lesson has no phrases yet."));
            return;
        }
        new PhraseLesson(course, lesson, previous).build();
    }

    private void build() {
        form = Lessons.form("PhraseLesson");
        bar = new Kit.Bar("LnBar", 0);
        bar.setPreferredW(com.codename1.ui.CN.convertToPixels(40));
        form.add(BorderLayout.NORTH, Lessons.top(form, lesson, bar, previous));
        body = Lessons.column();
        form.add(BorderLayout.CENTER, body);
        foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        form.add(BorderLayout.SOUTH, foot);
        phrase();
        form.show();
    }

    private PhraseDto current() {
        return phrases.get(index);
    }

    private void phrase() {
        listening = false;
        bar.setValue(index / (float) phrases.size());
        final PhraseDto p = current();
        body.removeAll();
        body.add(new Label(Lang.tr("SAY THIS PHRASE"), "LnPrompt"));
        com.codename1.components.SpanLabel big = Ui.text(p.text(), "LnPhrase");
        big.setName("phrase");
        body.add(big);
        if (p.translation() != null && p.translation().length() > 0) {
            body.add(Ui.text(p.translation(), "LnTranslation"));
        }
        Container listen = new Container(new FlowLayout(Component.CENTER));
        Button hear = new Button(Lang.tr("Listen"), "LnListen");
        hear.setName("listen");
        FontImage.setMaterialIcon(hear, FontImage.MATERIAL_VOLUME_UP, 3.6f);
        hear.addActionListener(e -> Voice.speak(p.text(), course.language(), false));
        Button slow = new Button(Lang.tr("Slowly"), "LnListen");
        slow.setName("listen-slow");
        FontImage.setMaterialIcon(slow, FontImage.MATERIAL_SLOW_MOTION_VIDEO, 3.6f);
        slow.addActionListener(e -> Voice.speak(p.text(), course.language(), true));
        if (Voice.canSpeak()) {
            listen.add(hear).add(slow);
            body.add(listen);
        }
        if (p.hint() != null && p.hint().length() > 0) {
            body.add(Ui.text(p.hint(), "LnHint"));
        }
        heardBox = new Container(new FlowLayout(Component.CENTER));
        heardBox.setName("heard");
        body.add(heardBox);
        verdictBox = new Container(BoxLayout.y());
        body.add(verdictBox);
        askToSpeak();
        form.revalidate();
        if (Voice.canSpeak()) {
            // The model first, as a teacher would.
            UITimer.timer(400, false, form, () -> Voice.speak(p.text(), course.language(), false));
        }
    }

    private void askToSpeak() {
        foot.removeAll();
        if (Voice.canListen()) {
            final Button mic = new Button("", "LnMic");
            mic.setName("mic");
            FontImage.setMaterialIcon(mic, FontImage.MATERIAL_MIC, 7);
            final Label caption = new Label(Lang.tr("Tap and speak"), "LnMicCaption");
            mic.addActionListener(e -> {
                if (listening) {
                    Voice.stop();
                    return;
                }
                listening = true;
                mic.setUIID("LnMicLive");
                caption.setText(Lang.tr("Listening..."));
                heardBox.removeAll();
                Voice.listen(course.language(), new Voice.Heard() {
                    @Override
                    public void partial(String text) {
                        heardBox.removeAll();
                        heardBox.add(new Label(text, "LnHeardRaw"));
                        form.revalidate();
                    }

                    @Override
                    public void heard(String text, float confidence, String[] alternatives) {
                        listening = false;
                        judge(text, alternatives, confidence);
                    }

                    @Override
                    public void nothing(String why) {
                        listening = false;
                        mic.setUIID("LnMic");
                        caption.setText(Lang.tr(why));
                        form.revalidate();
                    }
                });
                form.revalidate();
            });
            foot.add(FlowLayout.encloseCenter(mic));
            foot.add(caption);
        } else {
            final TextField typed = new TextField("", Lang.tr("Type what you would say"));
            typed.setUIID("LnTypeField");
            typed.setName("typed");
            foot.add(typed);
            foot.add(Ui.primary(Lang.tr("Check"), "check", e -> {
                if (typed.getText().trim().length() > 0) {
                    judge(typed.getText(), null, 1f);
                }
            }));
            typed.setDoneListener(e -> {
                if (typed.getText().trim().length() > 0) {
                    judge(typed.getText(), null, 1f);
                }
            });
        }
    }

    private void judge(String heard, String[] alternatives, float confidence) {
        spoken++;
        PronunciationScorer.Result result = PronunciationScorer.score(current().text(), heard,
                alternatives, confidence);
        best[index] = Math.max(best[index], result.score);
        heardBox.removeAll();
        for (PronunciationScorer.Word word : result.words) {
            Label l = new Label(word.text, word.good() ? "LnHeardGood"
                    : word.close() ? "LnHeardClose" : "LnHeardMiss");
            heardBox.add(l);
        }
        verdictBox.removeAll();
        boolean passed = result.score >= PronunciationScorer.CLOSE;
        Container verdict = new Container(new BorderLayout());
        verdict.setUIID(passed ? "LnVerdict" : "LnVerdictTry");
        verdict.setName("verdict");
        Container words = new Container(BoxLayout.y());
        String title = result.score >= 90 ? Lang.tr("Excellent!")
                : result.score >= PronunciationScorer.GOOD ? Lang.tr("Great job!")
                : passed ? Lang.tr("Nearly there") : Lang.tr("Let's try that again");
        words.add(new Label(title, passed ? "LnVerdictTitle" : "LnVerdictTitleTry"));
        List<PronunciationScorer.Word> missed = result.missed();
        if (!missed.isEmpty()) {
            StringBuilder list = new StringBuilder();
            for (PronunciationScorer.Word w : missed) {
                list.append(list.length() == 0 ? "" : ", ").append(w.text);
            }
            words.add(Ui.text(Lang.tr("Work on: {0}", list.toString()), "LnCourseMeta"));
        } else if (heard != null && heard.length() > 0) {
            words.add(Ui.text(Lang.tr("Heard: \"{0}\"", heard), "LnCourseMeta"));
        }
        verdict.add(BorderLayout.CENTER, words);
        Label score = new Label(result.score + "%", "LnVerdictScore");
        score.setName("score");
        verdict.add(BorderLayout.EAST, BorderLayout.centerAbsolute(score));
        verdictBox.add(verdict);

        foot.removeAll();
        Button next = Ui.primary(index + 1 < phrases.size() ? Lang.tr("Continue")
                : Lang.tr("Finish lesson"), "next", e -> advance());
        foot.add(next);
        foot.add(Ui.link(Lang.tr("Try again"), "again", e -> {
            verdictBox.removeAll();
            heardBox.removeAll();
            askToSpeak();
            form.revalidate();
        }));
        form.revalidate();
    }

    private void advance() {
        if (index + 1 < phrases.size()) {
            index++;
            phrase();
            return;
        }
        bar.setValue(1);
        int total = 0;
        for (int b : best) {
            total += b;
        }
        Lessons.finish(form, course, lesson, total / best.length,
                (int) ((System.currentTimeMillis() - started) / 1000), spoken, previous);
    }
}
