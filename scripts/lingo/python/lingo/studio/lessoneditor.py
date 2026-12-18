"""One lesson: a video the creator records or picks, phrases to practise
aloud, or a scene for the AI tutor to role-play."""
from java.com.codename1.appkit import Net
from java.com.codename1.capture import Capture, VideoCaptureConstraints
from java.com.codename1.io import FileSystemStorage, Log, Util
from java.com.codename1.ui import CN, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.util import Base64
from java.com.codenameone.examples.lingo.api import LessonDraftDto, PhraseDto, UploadDto

from lingo.net import api
from lingo.ui import lang, ui

# What the server accepts in one upload.
MAX_BYTES = 8 * 1024 * 1024


def show(course, previous):
    from lingo.studio import courseeditor, studiohome
    f = ui.form(lang.tr("New lesson"), "NewLesson")
    ui.back(f, previous)
    page = ui.page()
    kind = ["phrases"]
    video = [None]
    title = ui.field(page, lang.tr("Title"), "lesson-title", lang.tr("At the fruit stall"))
    summary = ui.field(page, lang.tr("In one line"), "lesson-summary", lang.tr("Ask for prices and quantities"))
    page.add(Label(lang.tr("Kind"), "LnLabel"))
    detail = Container(BoxLayout.y())
    phrases = []
    scenario = TextField("", lang.tr("You are a stallholder at a busy market..."), 20, TextField.ANY)
    scenario.setUIID("LnField")
    scenario.setName("lesson-scenario")
    scenario.setSingleLineTextArea(False)
    scenario.setRows(3)

    def uploaded(url):
        video[0] = url
        render()

    def addPhrase(e):
        phrases.append(_phraseFields())
        render()

    def picked(ev):
        upload(None if ev is None else ev.getSource(), uploaded)

    def render():
        detail.removeAll()
        if kind[0] == "phrases":
            detail.add(Label(lang.tr("Phrases to say aloud"), "LnLabel"))
            if len(phrases) == 0:
                phrases.append(_phraseFields())
            for p in phrases:
                pair = Container(GridLayout(1, 2))
                pair.add(p[0])
                pair.add(p[1])
                detail.add(pair)
            detail.add(ui.link(lang.tr("Add a phrase"), "add-phrase", addPhrase))
        elif kind[0] == "conversation":
            detail.add(Label(lang.tr("The scene the AI tutor plays"), "LnLabel"))
            detail.add(scenario)
            detail.add(ui.text(lang.tr("The tutor stays in the scene, speaks the course's language at its level, "
                                       "and corrects mistakes."), "LnFieldHint"))
        else:
            detail.add(Label(lang.tr("Video"), "LnLabel"))
            state = Label(lang.tr("No video yet") if video[0] is None else lang.tr("Video uploaded"),
                          "LnStepMeta" if video[0] is None else "LnTick")
            state.setName("video-state")
            detail.add(state)
            buttons = Container(GridLayout(1, 2))
            record = ui.secondary(lang.tr("Record"), "record", lambda e: Capture.captureVideo(
                VideoCaptureConstraints().preferredMaxLength(90).preferredMaxFileSize(MAX_BYTES), picked))
            FontImage.setMaterialIcon(record, FontImage.MATERIAL_VIDEOCAM, 3.6)
            pick = ui.secondary(lang.tr("Choose"), "pick", lambda e: CN.openGallery(picked, CN.GALLERY_VIDEO))
            FontImage.setMaterialIcon(pick, FontImage.MATERIAL_VIDEO_LIBRARY, 3.6)
            buttons.add(record)
            buttons.add(pick)
            detail.add(buttons)
            detail.add(ui.text(lang.tr("Up to 90 seconds and 8 MB. Learners can replay and seek."), "LnFieldHint"))
        page.revalidate()

    def chooseKind(v):
        kind[0] = v
        render()

    page.add(ui.choice("lesson-kind", [lang.tr("Phrases"), lang.tr("Talk"), lang.tr("Video")],
                       ["phrases", "conversation", "video"], kind[0], chooseKind))
    page.add(detail)
    render()

    def save(e):
        found = []
        for p in phrases:
            if p[0].getText().strip():
                found.append(PhraseDto(p[0].getText().strip(), p[1].getText().strip(), ""))
        if kind[0] == "conversation":
            minutes = 6
        elif kind[0] == "video":
            minutes = 4
        else:
            minutes = max(2, len(found))
        api.studio().addLesson(course.id(), LessonDraftDto(title.getText().strip(), kind[0],
                                                           summary.getText().strip(), found,
                                                           scenario.getText().strip(), video[0], minutes),
                               Net.to(lambda saved: courseeditor.edit(course.id(), studiohome.home()), ui.fail))

    page.add(ui.primary(lang.tr("Save lesson"), "save-lesson", save))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _phraseFields():
    text = TextField("", lang.tr("¿Cuánto cuesta?"))
    text.setUIID("LnField")
    text.setName("phrase-text")
    meaning = TextField("", lang.tr("How much is it?"))
    meaning.setUIID("LnField")
    meaning.setName("phrase-meaning")
    return [text, meaning]


def upload(path, done):
    """Sends the file at ``path`` to the server, which stores it and answers
    the address learners play it from."""
    if path is None:
        return
    try:
        stream = FileSystemStorage.getInstance().openInputStream(path)
        try:
            data = Util.readInputStream(stream)
        finally:
            stream.close()
    except OSError as unreadable:
        Log.p("Reading the video: " + str(unreadable))
        ui.say(lang.tr("The video could not be read"))
        return
    if len(data) > MAX_BYTES:
        ui.say(lang.tr("The video is over 8 MB. Record a shorter one."))
        return
    name = path[path.rfind("/") + 1:]
    mime = "video/quicktime" if name.endswith(".mov") else "video/mp4"
    ui.say(lang.tr("Uploading..."))
    api.studio().upload(UploadDto(name, mime, Base64.encodeNoNewline(data)),
                        Net.to(lambda up: done(up.url()), ui.fail))
