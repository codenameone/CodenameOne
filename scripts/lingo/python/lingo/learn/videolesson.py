"""A recorded lesson: the creator's video, streamed from the server (which
answers byte ranges, so the player can seek), and the key phrases under it to
hear again."""
from java.com.codename1.components import MediaPlayer
from java.com.codename1.ui import Button, CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.java.lang import System

from lingo.learn import kit, lessons
from lingo.net import api
from lingo.speech import voice
from lingo.ui import lang, ui


def show(course, lesson, previous):
    started = System.currentTimeMillis()
    f = lessons.form("VideoLesson")
    bar = kit.Bar("LnBar", 0.0)
    bar.setPreferredW(CN.convertToPixels(40))
    f.add(BorderLayout.NORTH, lessons.top(f, lesson, bar, previous))
    body = lessons.column()
    player = MediaPlayer()
    player.setUIID("LnVideo")
    player.setName("video")
    player.setLoop(False)
    # The learner opened the lesson to watch it: it starts at once.
    player.setAutoplay(True)
    player.setPreferredH(CN.getDisplayWidth() * 9 // 16)
    if lesson.videoUrl():
        player.setDataSource(api.absolute(lesson.videoUrl()))
    video = Container(BorderLayout())
    video.setUIID("LnVideo")
    video.add(BorderLayout.CENTER, player)
    body.add(video)
    body.add(ui.text(lesson.title(), "LnHello"))
    body.add(ui.text(lesson.summary(), "LnHelloSub"))
    language = course.language()
    if lesson.phrases() is not None and len(lesson.phrases()) > 0:
        body.add(Label(lang.tr("KEY PHRASES"), "LnPrompt"))
        for p in lesson.phrases():
            row = Container(BorderLayout())
            row.setUIID("LnStepCard")
            words = Container(BoxLayout.y())
            words.add(ui.text(p.text(), "LnStepTitle"))
            words.add(ui.text(p.translation(), "LnStepMeta"))
            row.add(BorderLayout.CENTER, words)
            if voice.canSpeak():
                hear = Button("", "LnListen")
                FontImage.setMaterialIcon(hear, FontImage.MATERIAL_VOLUME_UP, 3.6)
                hear.addActionListener(_speaker(p.text(), language))
                row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(hear))
            body.add(row)
    f.add(BorderLayout.CENTER, body)
    foot = Container(BoxLayout.y())
    foot.setUIID("LnLessonFoot")
    foot.setSafeArea(True)

    def watched(e):
        if player.getMedia() is not None:
            player.getMedia().pause()
        lessons.finish(f, course, lesson, 100, (System.currentTimeMillis() - started) // 1000, 0, previous)

    foot.add(ui.primary(lang.tr("I've watched it"), "watched", watched))
    f.add(BorderLayout.SOUTH, foot)
    f.show()


def _speaker(text, language):
    return lambda e: voice.speak(text, language, False)
