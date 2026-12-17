"""Making a course: its details first, then its lessons one by one, then
publishing it. A draft is seen by nobody but its creator."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import Style
from java.com.codenameone.examples.lingo.api import CourseDraftDto, Languages

from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui

LANGUAGES = ["es-ES", "fr-FR", "de-DE", "it-IT", "pt-BR", "ja-JP"]
LEVELS = ["A1", "A2", "B1", "B2", "C1"]
PRICES = ["0", "299", "499", "999"]
ACCENTS = ["indigo", "coral", "teal", "amber", "rose", "sky"]
CHECK = "✓"


def create(previous):
    from lingo.studio import studiohome
    f = ui.form(lang.tr("New course"), "NewCourse")
    ui.back(f, previous)
    page = ui.page()
    title = ui.field(page, lang.tr("Title"), "course-title", lang.tr("Spanish for the market"))
    summary = ui.field(page, lang.tr("What learners will be able to do"), "course-summary",
                       lang.tr("Order, haggle and chat with stallholders"))
    chosen = [LANGUAGES[0], LEVELS[0], PRICES[0], ACCENTS[0]]

    def setter(i):
        def put(v):
            chosen[i] = v

        return put

    page.add(Label(lang.tr("Language"), "LnLabel"))
    page.add(ui.choice("course-language", [Languages.name(c) for c in LANGUAGES], LANGUAGES, chosen[0],
                       setter(0), 3))
    page.add(Label(lang.tr("Level"), "LnLabel"))
    page.add(ui.choice("course-level", LEVELS, LEVELS, chosen[1], setter(1)))
    page.add(Label(lang.tr("Price"), "LnLabel"))
    page.add(ui.choice("course-price", [kit.money(int(p)) for p in PRICES], PRICES, chosen[2], setter(2)))
    page.add(ui.text(lang.tr("You keep 70% of every sale."), "LnFieldHint"))
    page.add(Label(lang.tr("Colour"), "LnLabel"))
    colours = Container(BoxLayout.x())
    swatches = []

    def picker(accent):
        def pick(e):
            chosen[3] = accent
            for j in range(len(swatches)):
                swatches[j].setText(CHECK if ACCENTS[j] == accent else " ")
            colours.revalidate()

        return pick

    for i in range(len(ACCENTS)):
        accent = ACCENTS[i]
        swatch = Label(CHECK if i == 0 else " ", kit.cover(accent))
        swatches.append(swatch)
        hit = BorderLayout.center(swatch)
        ui.tap(hit, "accent-" + accent, picker(accent))
        colours.add(hit)
    page.add(colours)

    def save(e):
        if len(title.getText().strip()) < 3:
            ui.say(lang.tr("Give the course a title"))
            return
        api.studio().createCourse(CourseDraftDto(title.getText().strip(), chosen[0], chosen[1],
                                                 summary.getText().strip(), int(chosen[2]), chosen[3]),
                                  Net.to(lambda course: edit(course.id(), studiohome.home()), ui.fail))

    page.add(ui.primary(lang.tr("Create course"), "save-course", save))
    f.add(BorderLayout.CENTER, page)
    f.show()


def edit(courseId, previous):
    from lingo.studio import studiohome
    f = ui.form(lang.tr("Course"), "EditCourse")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, lambda: studiohome.back())
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setUIID("LnCanvas")
    page.add(Skeleton(4, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()
    api.learn().course(courseId, Net.to(lambda detail: _fill(f, page, detail), ui.failed(page, None)))


def _fill(f, page, detail):
    from lingo.studio import lessoneditor, studiohome
    course = detail.course()
    page.removeAll()
    card = Container(BoxLayout.y())
    card.setUIID("LnCourseCard")
    card.add(kit.coverOf(course))
    body = Container(BoxLayout.y())
    body.setUIID("LnCourseBody")
    body.add(ui.text(course.title(), "LnCourseTitle"))
    body.add(ui.text(course.summary(), "LnCourseMeta"))
    body.add(Label((lang.tr("Published") if course.published() else lang.tr("Draft")) + ui.DOT
                   + kit.money(course.priceCents()), "LnKindTag" if course.published() else "LnDraftTag"))
    card.add(body)
    wrap = Container(BoxLayout.y())
    wrap.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
    wrap.getAllStyles().setPadding(4, 4, 12, 12)
    wrap.add(card)
    page.add(wrap)
    page.add(kit.section("Lessons", "Add", lambda: lessoneditor.show(course, f)))
    if len(detail.lessons()) == 0:
        page.add(ui.empty(FontImage.MATERIAL_PLAYLIST_ADD, lang.tr("No lessons yet"),
                          lang.tr("Add a video, phrases to practise or a conversation scene.")))
    n = 1
    for l in detail.lessons():
        row = ui.row(icon(l.kind()), str(n) + ". " + l.title(), ui.duration(l.minutes()) + ui.DOT + l.summary(), None)
        n += 1
        row.setUIID("LnStepCard")
        page.add(row)
    foot = Container(BoxLayout.y())
    foot.setUIID("LnLessonFoot")
    foot.setSafeArea(True)
    foot.add(ui.secondary(lang.tr("Add a lesson"), "add-lesson", lambda e: lessoneditor.show(course, f)))
    if not course.published():
        def published(c):
            ui.say(lang.tr("Your course is live"))
            studiohome.back()

        foot.add(ui.primary(lang.tr("Publish"), "publish",
                            lambda e: api.studio().publish(course.id(), Net.to(published, ui.fail))))
    old = f.getContentPane().getLayout().getSouth()
    if old is not None:
        old.remove()
    f.add(BorderLayout.SOUTH, foot)
    f.revalidate()


def icon(kind):
    if kind == "video":
        return FontImage.MATERIAL_SMART_DISPLAY
    if kind == "conversation":
        return FontImage.MATERIAL_FORUM
    return FontImage.MATERIAL_RECORD_VOICE_OVER
