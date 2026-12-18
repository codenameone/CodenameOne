"""Starts a lesson of any kind, and finishes it: the score goes to the
server, which answers with the experience, the streak and any badges, and the
reward screen shows them."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, Command, Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.lingo.api import AttemptDto

from lingo import telemetry
from lingo.learn import kit
from lingo.net import api
from lingo.speech import voice
from lingo.ui import ui


def start(course, lesson, previous):
    if lesson.kind() == "conversation":
        from lingo.learn import conversationlesson
        conversationlesson.show(course, lesson, previous)
    elif lesson.kind() == "video":
        from lingo.learn import videolesson
        videolesson.show(course, lesson, previous)
    else:
        from lingo.learn import phraselesson
        phraselesson.show(course, lesson, previous)


def finish(lessonForm, course, lesson, score, seconds, spoken, previous):
    """The lesson is over with ``score`` (0 to 100) after ``seconds``, having
    spoken ``spoken`` times."""
    from lingo.learn import rewardform
    voice.stop()
    telemetry.lessonDone(lesson.kind(), score)
    api.learn().attempt(lesson.id(), AttemptDto(score, seconds, spoken),
                        Net.to(lambda progress: rewardform.show(course, lesson, score, progress, previous),
                               ui.fail))


def top(f, lesson, bar, previous):
    """The bar across the top of a lesson: close, progress, and what the
    lesson is worth."""
    t = Container(BorderLayout())
    t.setUIID("LnLessonTop")
    t.setSafeArea(True)
    close = Button("", "LnClose")
    close.setName("close-lesson")
    FontImage.setMaterialIcon(close, FontImage.MATERIAL_CLOSE, 4.4)

    def leave(e):
        voice.stop()
        previous.showBack()

    close.addActionListener(leave)
    f.getToolbar().hideToolbar()
    f.setBackCommand(Command.create("", None, leave))
    t.add(BorderLayout.WEST, close)
    t.add(BorderLayout.CENTER, BorderLayout.centerAbsolute(bar))
    t.add(BorderLayout.EAST, kit.pill(FontImage.MATERIAL_BOLT, "+" + str(lesson.xp()), "LnXpChip"))
    return t


def form(name):
    f = ui.form("", name)
    # The column inside carries the padding; the form and its content pane
    # only the colour, or the margins add up three times over.
    f.setUIID("LnLessonForm")
    f.getContentPane().setUIID("LnLessonForm")
    f.getToolbar().hideToolbar()
    return f


def column():
    c = Container(BoxLayout.y())
    c.setScrollableY(True)
    c.setScrollVisible(False)
    c.setUIID("LnLessonBody")
    return c
