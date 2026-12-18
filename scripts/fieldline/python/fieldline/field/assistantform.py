"""A conversation with the field assistant.

For a technician it is a second pair of eyes: opened from a job it already
knows the equipment, the checklist and the photos, and answers from the
manuals. For a dispatcher it is a way to say what happened -- "Dana is out
Thursday" -- and have the planner act on it; the re-plan that comes back is
shown as a card with every job that moved.

The model is called by the server, never from the phone, so no key is in the
app.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.fieldline.api import AssistantRequestDto, ChatTurnDto
from java.java.util import ArrayList

from fieldline import telemetry
from fieldline.net import session
from fieldline.ui import lang, ui
from fieldline.ui.pulse import Pulse


class AssistantForm:
    def __init__(self, on, jobId):
        self._jobId = jobId
        self._form = on
        # Everything but the title: the screen's content, or a pane of the
        # console.
        self.root = Container(BorderLayout())
        self._thread = Container(BoxLayout.y())
        self._history = ArrayList()
        self._input = TextField("", "", 20, TextField.ANY)
        self._suggestions = Container(FlowLayout())
        self._typing = None
        self._thread.setUIID("FlThread")
        self._thread.setScrollableY(True)
        self._thread.setScrollVisible(False)
        self._thread.setName("thread")
        compose = Container(BorderLayout())
        compose.setUIID("FlCompose")
        compose.setSafeArea(True)
        self._input.setUIID("FlComposeField")
        self._input.setHint(lang.tr("Ask anything about the work"))
        self._input.setName("message")
        self._input.setDoneListener(lambda e: self._send(self._input.getText()))
        send = ui.round(FontImage.MATERIAL_ARROW_UPWARD, "send", lambda e: self._send(self._input.getText()))
        send.setUIID("FlSend")
        # Drawn again in the send button's own colours: the icon is painted
        # from the style it is made with, and the round map button's white
        # background had come along as a square behind the arrow.
        ui.icon(send, FontImage.MATERIAL_ARROW_UPWARD, 4.0)
        compose.add(BorderLayout.CENTER, self._input)
        compose.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(send))
        south = Container(BoxLayout.y())
        self._suggestions.setUIID("FlSuggestions")
        south.add(self._suggestions).add(compose)
        self.root.add(BorderLayout.CENTER, self._thread)
        self.root.add(BorderLayout.SOUTH, south)
        self._welcome()

    def _welcome(self):
        desk = self._jobId is None and _isDispatchMode()
        hello = Container(BoxLayout.y())
        hello.setUIID("FlAssistantHello")
        spark = Label("", "FlAssistantSpark")
        ui.icon(spark, FontImage.MATERIAL_AUTO_AWESOME, 7.0)
        hello.add(FlowLayout.encloseCenter(spark))
        if desk:
            title = "Ask the dispatcher's assistant"
        elif self._jobId is None:
            title = "Your field assistant"
        else:
            title = "Ask about this job"
        hello.add(FlowLayout.encloseCenter(ui.label(title, "FlAssistantTitle")))
        hello.add(ui.text("Tell it who is out, which jobs are urgent, or ask who is free. It plans "
                          "with the same optimizer as the board." if desk else
                          "It knows your equipment manuals and, from a job, the checklist and the "
                          "photos you took.", "FlAssistantText"))
        self._thread.add(hello)
        if desk:
            ideas = ["Dana Okafor is out tomorrow, cover her jobs", "Who has the most driving today?",
                     "What is still unassigned?"]
        elif self._jobId is None:
            ideas = ["How do I reset a tripped rooftop unit?", "Torque for a 3/4 inch flare fitting?",
                     "What does error E4 mean on a boiler?"]
        else:
            ideas = ["What could cause this?", "Which parts should I bring?", "Is it safe to keep running?"]
        for idea in ideas:
            chip = Button(lang.tr(idea), "FlSuggestion")
            chip.addActionListener(lambda e, chip=chip: self._send(chip.getText()))
            self._suggestions.add(chip)

    def _send(self, words):
        message = "" if words is None else words.strip()
        if not message:
            return
        self._input.setText("")
        self._suggestions.removeAll()
        self._thread.add(self._bubble(message, True))
        self._typing = self._typingBubble()
        self._thread.add(self._typing)
        self._scrollToEnd()
        telemetry.assistantAsked("general" if self._jobId is None else "job")
        request = AssistantRequestDto(message, ArrayList(self._history), self._jobId)
        self._history.add(ChatTurnDto("user", message))

        def failed(status, why):
            self._dropTyping()
            self._thread.add(self._bubble(lang.tr("I could not answer that: {0}", why), False))
            self._scrollToEnd()

        api().ask(request, Net.to(self._answered, failed))

    def _answered(self, reply):
        from fieldline.dispatch import runview
        self._dropTyping()
        self._history.add(ChatTurnDto("assistant", reply.reply()))
        self._thread.add(self._bubble(reply.reply(), False))
        if reply.run() is not None:
            self._thread.add(runview.card(self._form, reply.run()))
        # reply.actions() records what the assistant already did. It is not
        # offered as suggestion chips: tapping one sent the summary of a
        # finished re-plan back as a new question, under a card that already
        # shows the same change.
        if reply.source() == "demo":
            self._thread.add(FlowLayout.encloseCenter(
                ui.label("Demo answers: no model is configured on this server", "FlDemoNote")))
        self._scrollToEnd()

    def _bubble(self, words, mine):
        row = Container(BorderLayout())
        row.setUIID("FlBubbleRow")
        bubble = Container(BoxLayout.y())
        bubble.setUIID("FlBubbleMine" if mine else "FlBubble")
        bubble.add(ui.text(words, "FlBubbleTextMine" if mine else "FlBubbleText"))
        if mine:
            row.add(BorderLayout.EAST, bubble)
        else:
            spark = Label("", "FlBubbleAvatar")
            ui.icon(spark, FontImage.MATERIAL_AUTO_AWESOME, 3.0)
            row.add(BorderLayout.WEST, FlowLayout.encloseIn(spark))
            row.add(BorderLayout.CENTER, bubble)
        return row

    def _typingBubble(self):
        row = Container(BorderLayout())
        row.setUIID("FlBubbleRow")
        bubble = Container(FlowLayout())
        bubble.setUIID("FlBubble")
        bubble.add(Pulse())
        bubble.add(ui.label("Thinking...", "FlBubbleText"))
        row.add(BorderLayout.WEST, bubble)
        row.setName("typing")
        return row

    def _dropTyping(self):
        if self._typing is not None:
            self._typing.remove()
            self._typing = None

    def _scrollToEnd(self):
        def last():
            n = self._thread.getComponentCount()
            if n > 0:
                self._thread.scrollComponentToVisible(self._thread.getComponentAt(n - 1))

        ui.relayout(self._form, last)


def api():
    from fieldline.net import api as net
    return net.field()


def show(previous, jobId):
    """``jobId`` is the job the question is about, or None for one in
    general."""
    chat = AssistantForm(ui.form("Assistant" if jobId is None else lang.tr("Assistant") + ui.DOT + jobId,
                                 "Assistant"), jobId)
    ui.back(chat._form, previous)
    chat._form.add(BorderLayout.CENTER, chat.root)
    chat._form.show()


def pane(on, jobId):
    """The conversation as a pane of a screen that is already up: ``on`` is
    the screen it is on, where a re-plan's card opens its details from."""
    chat = AssistantForm(on, jobId)
    chat.root.setName("Assistant")
    return chat.root


def _isDispatchMode():
    from fieldline.ui import nav
    user = session.user()
    return user is not None and nav.mode(user) == nav.DISPATCH
