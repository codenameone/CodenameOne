"""A role-play with the AI tutor: a scene, then turns. The learner speaks (or
types), the tutor answers aloud in the lesson's language and, when the learner
slipped, adds a correction under its reply.

Who answers is ``ai.tutors``' choice -- the phone's own model, the one the app
downloaded, the cloud (only when the learner allowed it) or a scripted partner
-- and the screen says which, so nobody wonders where their voice went."""
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.ui.plaf import Style
from java.com.codenameone.examples.lingo.api import Languages, TutorTurnDto
from java.java.lang import System

from lingo import telemetry
from lingo.ai import tutors
from lingo.learn import kit, lessons
from lingo.speech import voice
from lingo.ui import lang, ui

# The learner's turns that make a lesson.
TURNS = 4


def show(course, lesson, previous):
    ConversationLesson(course, lesson, previous).build()


class _Ears(voice.Heard):
    def __init__(self, chat, field, send):
        self._chat = chat
        self._field = field
        self._send = send

    def partial(self, text):
        self._field.setText(text)

    def heard(self, text, confidence, alternatives):
        self._chat.say(text)

    def nothing(self, why):
        self._send.setUIID("LnMic")
        ui.say(why)


class ConversationLesson:
    def __init__(self, course, lesson, previous):
        self.course = course
        self.lesson = lesson
        self.previous = previous
        self.turns = []
        self.started = System.currentTimeMillis()
        self.engine = tutors.engine()
        self.said = 0
        self.fixes = 0
        self.waiting = False
        self.form = None
        self.bar = None
        self.thread = None
        self.foot = None
        self.typing = None

    def build(self):
        from lingo.learn import tutorform
        f = lessons.form("ConversationLesson")
        self.form = f
        f.setUIID("LnThread")
        f.getContentPane().setUIID("LnThread")
        self.bar = kit.Bar("LnBar", 0.0)
        self.bar.setPreferredW(CN.convertToPixels(40))
        f.add(BorderLayout.NORTH, lessons.top(f, self.lesson, self.bar, self.previous))
        thread = Container(BoxLayout.y())
        self.thread = thread
        thread.setUIID("LnThread")
        thread.setScrollableY(True)
        thread.setScrollVisible(False)
        thread.setName("thread")
        engineRow = Container(FlowLayout(Component.CENTER))
        who = kit.pill(self._engineIcon(), lang.tr(tutors.describe(self.engine.kind())), "LnEngine")
        who.setName("engine")
        engineRow.add(who)
        thread.add(engineRow)
        scene = Container(BoxLayout.y())
        scene.setUIID("LnScene")
        scene.add(Label(self.lesson.title(), "LnStepTitle"))
        scenario = self.lesson.scenario()
        scene.add(ui.text(self.lesson.summary() if not scenario else scenario, "LnCourseMeta"))
        thread.add(scene)
        if tutors.canDownload() and not tutors.downloading():
            offer = ui.row(FontImage.MATERIAL_DOWNLOAD_FOR_OFFLINE, lang.tr("Get the offline AI tutor"),
                           lang.tr("Runs on this phone. Free, private, 470 MB."), None)
            ui.tap(offer, "offer-model", lambda e: tutorform.show(f))
            offer.setUIID("LnScene")
            thread.add(offer)
        self.typing = Label(lang.tr("Typing..."), "LnTyping")
        f.add(BorderLayout.CENTER, thread)
        self.foot = Container(BoxLayout.y())
        self.foot.setUIID("LnLessonFoot")
        self.foot.setSafeArea(True)
        f.add(BorderLayout.SOUTH, self.foot)
        f.show()
        self._ask()

    def _engineIcon(self):
        kind = self.engine.kind()
        if kind == tutors.CLOUD:
            return FontImage.MATERIAL_CLOUD
        if kind == tutors.SCRIPTED:
            return FontImage.MATERIAL_CHAT
        return FontImage.MATERIAL_PHONE_IPHONE

    def _ask(self):
        """The tutor's turn."""
        self.waiting = True
        self.thread.add(self.typing)
        self._compose()
        self.form.revalidate()
        self.thread.scrollComponentToVisible(self.typing)
        telemetry.tutorTurn(self.engine.kind())
        thread = self.thread

        def said(text, correction):
            self.waiting = False
            self.typing.remove()
            if correction:
                self.fixes += 1
                fix = ui.text(lang.tr("Better: {0}", correction), "LnFix")
                fix.setName("fix")
                thread.add(fix)
            self.turns.append(TutorTurnDto("assistant", text))
            thread.add(self._bubble(text, False))
            voice.speak(text, self.course.language(), False)
            self._compose()
            self.form.revalidate()

            # After the layout that gives the wrapped bubble its height, or
            # the scroll stops short of its last line.
            def scroll():
                thread.revalidate()
                thread.scrollComponentToVisible(thread.getComponentAt(thread.getComponentCount() - 1))

            CN.callSerially(scroll)

        def failed(why):
            self.waiting = False
            self.typing.remove()
            ui.say(why)
            self._compose()
            self.form.revalidate()

        self.engine.reply(self.course.language(), self.course.level(), self.lesson.scenario(), self.turns,
                          said, failed)

    def _bubble(self, text, mine):
        b = Container(BorderLayout())
        b.setUIID("LnBubbleMe" if mine else "LnBubbleTutor")
        b.setName("said" if mine else "tutor-said")
        b.add(BorderLayout.CENTER, ui.text(text, "LnBubbleTextMe" if mine else "LnBubbleText"))
        if not mine and voice.canSpeak():
            again = Button("", "LnBubbleSpeak")
            FontImage.setMaterialIcon(again, FontImage.MATERIAL_VOLUME_UP, 3.6)
            language = self.course.language()
            again.addActionListener(lambda e: voice.speak(text, language, False))
            b.add(BorderLayout.EAST, BorderLayout.north(again))
        return b

    def _compose(self):
        """The learner's turn: the microphone, or a field where there is
        none, and the way out once enough was said."""
        foot = self.foot
        foot.removeAll()
        if self.said >= TURNS and not self.waiting:
            foot.add(ui.primary(lang.tr("Finish conversation"), "finish", lambda e: self._finish()))

            def more(e):
                self.said = -100
                self._compose()
                self.form.revalidate()

            foot.add(ui.link(lang.tr("Keep talking"), "more", more))
            return
        row = Container(BorderLayout())
        field = TextField("", lang.tr("Reply in {0}", Languages.name(self.course.language())))
        field.setUIID("LnTypeField")
        field.setName("reply")
        field.setEnabled(not self.waiting)
        row.add(BorderLayout.CENTER, field)
        send = Button("", "LnMic")
        send.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        send.getAllStyles().setPadding(3, 3, 3, 3)
        send.getAllStyles().setMargin(0, 0, 4, 0)
        send.setEnabled(not self.waiting)
        row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(send))
        if voice.canListen():
            send.setName("mic")
            FontImage.setMaterialIcon(send, FontImage.MATERIAL_MIC, 4.4)

            def listen(e):
                if field.getText().strip():
                    self.say(field.getText())
                    return
                send.setUIID("LnMicLive")
                voice.listen(self.course.language(), _Ears(self, field, send))

            send.addActionListener(listen)
        else:
            send.setName("send")
            FontImage.setMaterialIcon(send, FontImage.MATERIAL_SEND, 4.4)
            send.addActionListener(lambda e: self.say(field.getText()))
        field.setDoneListener(lambda e: self.say(field.getText()))
        foot.add(row)
        if 0 < self.said < TURNS:
            self.bar.setValue(self.said / TURNS)

    def say(self, text):
        if self.waiting or text is None or not text.strip():
            return
        self.said += 1
        self.bar.setValue(min(1.0, max(0, self.said) / TURNS))
        self.turns.append(TutorTurnDto("user", text.strip()))
        self.thread.add(self._bubble(text.strip(), True))
        self._ask()

    def _finish(self):
        learner = 0
        for t in self.turns:
            if t.role() == "user":
                learner += 1
        score = max(50, 100 - self.fixes * 100 // max(1, learner) // 2)
        lessons.finish(self.form, self.course, self.lesson, score,
                       (System.currentTimeMillis() - self.started) // 1000, learner, self.previous)
