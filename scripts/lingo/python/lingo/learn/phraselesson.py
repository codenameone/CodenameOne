"""The pronunciation drill: hear a phrase, say it, see which words landed.

The device's recognizer turns the learner's voice into words, and
``speech.pronunciation`` holds them against the phrase word by word. A word
heard right is green, one nearly right amber, one missed red -- so the learner
knows what to work on, not just a number. Where the device cannot listen, the
learner types the phrase instead and the drill checks the spelling."""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.ui.util import UITimer
from java.java.lang import System

from lingo.learn import kit, lessons
from lingo.speech import pronunciation, voice
from lingo.ui import lang, ui


def show(course, lesson, previous):
    if lesson.phrases() is None or len(lesson.phrases()) == 0:
        ui.say(lang.tr("This lesson has no phrases yet."))
        return
    PhraseLesson(course, lesson, previous).build()


class _Ears(voice.Heard):
    def __init__(self, drill, mic, caption):
        self._drill = drill
        self._mic = mic
        self._caption = caption

    def partial(self, text):
        self._drill.heardBox.removeAll()
        self._drill.heardBox.add(Label(text, "LnHeardRaw"))
        self._drill.form.revalidate()

    def heard(self, text, confidence, alternatives):
        self._drill.listening = False
        self._drill.judge(text, alternatives, confidence)

    def nothing(self, why):
        self._drill.listening = False
        self._mic.setUIID("LnMic")
        self._caption.setText(lang.tr(why))
        self._drill.form.revalidate()


class PhraseLesson:
    def __init__(self, course, lesson, previous):
        self.course = course
        self.lesson = lesson
        self.previous = previous
        self.phrases = lesson.phrases()
        self.best = [0] * max(1, len(self.phrases))
        self.started = System.currentTimeMillis()
        self.index = 0
        self.spoken = 0
        self.listening = False
        self.form = None
        self.bar = None
        self.body = None
        self.foot = None
        self.heardBox = None
        self.verdictBox = None

    def build(self):
        self.form = lessons.form("PhraseLesson")
        self.bar = kit.Bar("LnBar", 0.0)
        self.bar.setPreferredW(CN.convertToPixels(40))
        self.form.add(BorderLayout.NORTH, lessons.top(self.form, self.lesson, self.bar, self.previous))
        self.body = lessons.column()
        self.form.add(BorderLayout.CENTER, self.body)
        self.foot = Container(BoxLayout.y())
        self.foot.setUIID("LnLessonFoot")
        self.foot.setSafeArea(True)
        self.form.add(BorderLayout.SOUTH, self.foot)
        self._phrase()
        self.form.show()

    def _current(self):
        return self.phrases[self.index]

    def _phrase(self):
        self.listening = False
        self.bar.setValue(self.index / len(self.phrases))
        p = self._current()
        language = self.course.language()
        body = self.body
        body.removeAll()
        body.add(Label(lang.tr("SAY THIS PHRASE"), "LnPrompt"))
        big = ui.text(p.text(), "LnPhrase")
        big.setName("phrase")
        body.add(big)
        if p.translation():
            body.add(ui.text(p.translation(), "LnTranslation"))
        listen = Container(FlowLayout(Component.CENTER))
        hear = Button(lang.tr("Listen"), "LnListen")
        hear.setName("listen")
        FontImage.setMaterialIcon(hear, FontImage.MATERIAL_VOLUME_UP, 3.6)
        hear.addActionListener(lambda e: voice.speak(p.text(), language, False))
        slow = Button(lang.tr("Slowly"), "LnListen")
        slow.setName("listen-slow")
        FontImage.setMaterialIcon(slow, FontImage.MATERIAL_SLOW_MOTION_VIDEO, 3.6)
        slow.addActionListener(lambda e: voice.speak(p.text(), language, True))
        if voice.canSpeak():
            listen.add(hear).add(slow)
            body.add(listen)
        if p.hint():
            body.add(ui.text(p.hint(), "LnHint"))
        self.heardBox = Container(FlowLayout(Component.CENTER))
        self.heardBox.setName("heard")
        body.add(self.heardBox)
        self.verdictBox = Container(BoxLayout.y())
        body.add(self.verdictBox)
        self._askToSpeak()
        self.form.revalidate()
        if voice.canSpeak():
            # The model first, as a teacher would.
            UITimer.timer(400, False, self.form, lambda: voice.speak(p.text(), language, False))

    def _askToSpeak(self):
        foot = self.foot
        foot.removeAll()
        if voice.canListen():
            mic = Button("", "LnMic")
            mic.setName("mic")
            FontImage.setMaterialIcon(mic, FontImage.MATERIAL_MIC, 7.0)
            caption = Label(lang.tr("Tap and speak"), "LnMicCaption")

            def tapped(e):
                if self.listening:
                    voice.stop()
                    return
                self.listening = True
                mic.setUIID("LnMicLive")
                caption.setText(lang.tr("Listening..."))
                self.heardBox.removeAll()
                voice.listen(self.course.language(), _Ears(self, mic, caption))
                self.form.revalidate()

            mic.addActionListener(tapped)
            foot.add(FlowLayout.encloseCenter(mic))
            foot.add(caption)
        else:
            typed = TextField("", lang.tr("Type what you would say"))
            typed.setUIID("LnTypeField")
            typed.setName("typed")

            def check(e):
                if typed.getText().strip():
                    self.judge(typed.getText(), None, 1.0)

            foot.add(typed)
            foot.add(ui.primary(lang.tr("Check"), "check", check))
            typed.setDoneListener(check)

    def judge(self, heard, alternatives, confidence):
        self.spoken += 1
        result = pronunciation.score(self._current().text(), heard, alternatives, confidence)
        self.best[self.index] = max(self.best[self.index], result.score)
        self.heardBox.removeAll()
        for word in result.words:
            uiid = "LnHeardGood" if word.good() else "LnHeardClose" if word.close() else "LnHeardMiss"
            self.heardBox.add(Label(word.text, uiid))
        self.verdictBox.removeAll()
        passed = result.score >= pronunciation.CLOSE
        verdict = Container(BorderLayout())
        verdict.setUIID("LnVerdict" if passed else "LnVerdictTry")
        verdict.setName("verdict")
        words = Container(BoxLayout.y())
        if result.score >= 90:
            title = lang.tr("Excellent!")
        elif result.score >= pronunciation.GOOD:
            title = lang.tr("Great job!")
        elif passed:
            title = lang.tr("Nearly there")
        else:
            title = lang.tr("Let's try that again")
        words.add(Label(title, "LnVerdictTitle" if passed else "LnVerdictTitleTry"))
        missed = result.missed()
        if missed:
            words.add(ui.text(lang.tr("Work on: {0}", ", ".join([w.text for w in missed])), "LnCourseMeta"))
        elif heard:
            words.add(ui.text(lang.tr("Heard: \"{0}\"", heard), "LnCourseMeta"))
        verdict.add(BorderLayout.CENTER, words)
        score = Label(str(result.score) + "%", "LnVerdictScore")
        score.setName("score")
        verdict.add(BorderLayout.EAST, BorderLayout.centerAbsolute(score))
        self.verdictBox.add(verdict)
        self.foot.removeAll()
        self.foot.add(ui.primary(lang.tr("Continue") if self.index + 1 < len(self.phrases)
                                 else lang.tr("Finish lesson"), "next", lambda e: self._advance()))

        def again(e):
            self.verdictBox.removeAll()
            self.heardBox.removeAll()
            self._askToSpeak()
            self.form.revalidate()

        self.foot.add(ui.link(lang.tr("Try again"), "again", again))
        self.form.revalidate()

    def _advance(self):
        if self.index + 1 < len(self.phrases):
            self.index += 1
            self._phrase()
            return
        self.bar.setValue(1.0)
        total = sum(self.best)
        lessons.finish(self.form, self.course, self.lesson, total // len(self.best),
                       (System.currentTimeMillis() - self.started) // 1000, self.spoken, self.previous)
