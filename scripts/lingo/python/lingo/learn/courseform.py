"""A course: its coloured header, then its lessons as a path -- done ones
ticked, the next one outlined, the rest locked until it is done."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.com.codenameone.examples.lingo.api import Languages

from lingo.learn import kit, lessons
from lingo.net import api
from lingo.ui import lang, ui


def continueCourse(courseId, previous):
    """Opens the course's next lesson straight away: the home screen's
    "Practice now"."""
    def loaded(detail):
        nxt = next_(detail)
        if nxt is None:
            show(courseId, previous)
        else:
            lessons.start(detail.course(), nxt, previous)

    api.learn().course(courseId, Net.to(loaded, ui.fail))


def show(courseId, previous):
    f = ui.form("", "Course")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setUIID("LnCanvas")
    page.add(Skeleton(5, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()
    _load(f, page, courseId, previous)


def _load(f, page, courseId, previous):
    api.learn().course(courseId, Net.to(lambda detail: _fill(f, page, detail, previous),
                                        ui.failed(page, lambda: _load(f, page, courseId, previous))))


def _fill(f, page, detail, previous):
    from lingo.learn import checkout, qaform
    course = detail.course()
    page.removeAll()
    accent = UIManager.getInstance().getComponentStyle(kit.cover(course.accent())).getBgColor()
    f.getToolbar().getAllStyles().setBgColor(accent)
    f.getToolbar().getAllStyles().setBgTransparency(255)
    head = Container(BoxLayout.y())
    head.setUIID("LnCourseHead")
    head.getAllStyles().setBgColor(accent)
    tags = Container(BoxLayout.x())
    tags.add(Label(Languages.name(course.language()) + ui.DOT + course.level(), "LnCoverTag"))
    head.add(tags)
    head.add(ui.text(course.title(), "LnCourseHeadTitle"))
    head.add(ui.text(course.summary(), "LnCourseHeadText"))
    by = lang.tr("Led by the AI tutor") if course.kind() == "ai" else lang.tr("by {0}", course.creatorName())
    head.add(Label(by + ui.DOT + lang.tr("{0} lessons", str(course.lessons())) + ui.DOT
                   + ui.duration(course.minutes()), "LnCourseHeadMeta"))
    if course.enrolled() and course.lessons() > 0:
        head.add(kit.Bar("LnBarGold", course.completedLessons() / course.lessons()))
    page.add(head)
    nxt = next_(detail)
    page.add(kit.section("Lessons", None, None))
    position = 1
    opened = course.enrolled() or course.owned()
    for lesson in detail.lessons():
        isNext = nxt is not None and lesson.id() == nxt.id()
        page.add(_step(f, course, lesson, isNext, position, opened))
        position += 1
    if course.kind() != "ai":
        page.add(kit.section("Community", None, None))
        actions = Container(BoxLayout.y())
        qa = ui.row(FontImage.MATERIAL_FORUM, lang.tr("Questions and answers"),
                    lang.tr("Ask the creator and other learners"), None)
        actions.add(qa)
        ui.tap(qa, "qa", lambda e: qaform.show(course, f))
        if not course.owned() and course.creator() is not None and len(course.creator()) > 0:
            tip = ui.row(FontImage.MATERIAL_VOLUNTEER_ACTIVISM, lang.tr("Tip {0}", course.creatorName()),
                         lang.tr("Say thanks with $2. All of it goes to them."), None)
            actions.add(tip)
            ui.tap(tip, "tip", lambda e: checkout.show(
                "tip", course.id(), 200, lang.tr("A tip for {0}", course.creatorName()), course.title(),
                lambda r: ui.say(lang.tr("Thank you for supporting {0}", course.creatorName()))))
        wrap = Container(BoxLayout.y())
        wrap.setUIID("LnBlock")
        wrap.add(actions)
        page.add(wrap)
    spacer = Label(" ")
    spacer.setPreferredH(CN.convertToPixels(4))
    page.add(spacer)
    foot = Container(BoxLayout.y())
    foot.setUIID("LnLessonFoot")
    foot.setSafeArea(True)
    if opened:
        if nxt is None:
            first = detail.lessons()[0]
            action = ui.primary(lang.tr("Practise again"), "start", lambda e: lessons.start(course, first, f))
        else:
            label = lang.tr("Start course") if nxt.position() == 1 and course.completedLessons() == 0 \
                else lang.tr("Continue: {0}", nxt.title())
            action = ui.primary(label, "start", lambda e: lessons.start(course, nxt, f))
    elif course.priceCents() > 0:
        action = ui.primary(lang.tr("Buy for {0}", kit.money(course.priceCents())), "buy",
                            lambda e: checkout.show("course", course.id(), course.priceCents(), course.title(),
                                                    lang.tr("Lifetime access, by {0}", course.creatorName()),
                                                    lambda r: show(course.id(), previous)))
    else:
        def enrolled(c):
            ui.say(lang.tr("You're enrolled. Let's start!"))
            show(course.id(), previous)

        action = ui.primary(lang.tr("Enrol for free"), "enroll",
                            lambda e: api.learn().enroll(course.id(), Net.to(enrolled, ui.fail)))
    foot.add(action)
    if f.getContentPane().getComponentCount() > 1:
        old = f.getContentPane().getLayout().getSouth()
        if old is not None:
            old.remove()
    f.add(BorderLayout.SOUTH, foot)
    f.revalidate()


def _step(f, course, lesson, isNext, position, opened):
    row = Container(BorderLayout())
    row.setUIID("LnStep")
    row.setName("lesson-" + lesson.id())
    if lesson.completed():
        node = kit.glyph(FontImage.MATERIAL_CHECK, "LnStepNodeDone", 3.4)
    elif lesson.locked() or not opened:
        node = kit.glyph(FontImage.MATERIAL_LOCK, "LnStepNodeLocked", 3.4)
    else:
        node = kit.glyph(icon(lesson.kind()), "LnStepNode", 3.4)
    row.add(BorderLayout.WEST, BorderLayout.centerAbsolute(node))
    card = Container(BorderLayout())
    card.setUIID("LnStepCardNext" if isNext and opened else "LnStepCard")
    words = Container(BoxLayout.y())
    words.add(ui.text(lesson.title(), "LnStepTitle"))
    # A done lesson shows its best score instead of what it takes, so the
    # line stays one line.
    if lesson.completed() and lesson.bestScore() > 0:
        rest = lang.tr("best {0}%", str(lesson.bestScore()))
    else:
        rest = ui.duration(lesson.minutes()) + ui.DOT + "+" + str(lesson.xp()) + " XP"
    words.add(ui.text(kindName(lesson.kind()) + ui.DOT + rest, "LnStepMeta"))
    card.add(BorderLayout.CENTER, words)
    if isNext and opened:
        card.add(BorderLayout.EAST,
                 BorderLayout.centerAbsolute(kit.glyph(FontImage.MATERIAL_PLAY_CIRCLE, "LnSectionLink", 5.4)))
    row.add(BorderLayout.CENTER, card)
    if opened and not lesson.locked():
        ui.tap(row, "open-" + lesson.id(), lambda e: lessons.start(course, lesson, f))
    return row


def next_(detail):
    for lesson in detail.lessons():
        if not lesson.completed():
            return lesson
    return None


def icon(kind):
    if kind == "conversation":
        return FontImage.MATERIAL_FORUM
    if kind == "video":
        return FontImage.MATERIAL_PLAY_ARROW
    return FontImage.MATERIAL_RECORD_VOICE_OVER


def kindName(kind):
    if kind == "conversation":
        return lang.tr("Conversation")
    if kind == "video":
        return lang.tr("Video")
    return lang.tr("Pronunciation")
