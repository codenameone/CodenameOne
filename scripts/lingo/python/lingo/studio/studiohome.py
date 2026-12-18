"""The creator's studio: what they earned, their courses (drafts and
published), their live classes -- and the button to make something new."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Button, CN, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.plaf import Style
from java.com.codenameone.examples.lingo.api import Languages

from lingo.learn import kit
from lingo.live import livechannel
from lingo.net import api, session
from lingo.ui import lang, nav, ui

_current = None


def back():
    """Back to the studio, refreshed."""
    if _current is None or not nav.isHome(_current.form()):
        nav.home()
        return
    _current.load()
    _current.form().showBack()


def home():
    return None if _current is None else _current.form()


class _Listener(livechannel.Adapter):
    def __init__(self, studio):
        self._studio = studio

    def sessionChanged(self, id, state):
        if nav.isHome(self._studio.form()):
            self._studio.load()


class StudioHome:
    def __init__(self):
        self._form = None
        self._page = None

    def start(self):
        global _current
        _current = self
        f = ui.form("", "StudioHome")
        self._form = f
        f.getToolbar().hideToolbar()
        f.setUIID("LnCanvas")
        f.getContentPane().setUIID("LnCanvas")
        page = Container(BoxLayout.y())
        self._page = page
        page.setUIID("LnCanvas")
        page.setScrollableY(True)
        page.setScrollVisible(False)
        page.setSafeArea(True)
        page.setName("studio")
        # Courses and classes are started from the "New" and "Schedule"
        # links of their own sections, so nothing floats over the page.
        f.add(BorderLayout.CENTER, page)
        livechannel.listen(_Listener(self))
        self.load()

    def form(self):
        return self._form

    def load(self):
        page = self._page
        page.removeAll()
        page.add(self._head())
        page.add(Skeleton(4, "LnSkeleton"))
        page.revalidate()
        api.studio().studio(Net.to(self._fill, ui.failed(page, self.load)))

    def _head(self):
        from lingo.learn import accountsform
        user = session.user()
        top = Container(BorderLayout())
        top.setUIID("LnHomeTop")
        words = Container(BoxLayout.y())
        words.add(Label(lang.tr("Studio"), "LnHello"))
        words.add(Label("" if user is None else user.displayName(), "LnHelloSub"))
        top.add(BorderLayout.CENTER, words)
        east = Container(BoxLayout.x())
        if user is not None and user.admin():
            # Where a deployment makes its creators: registering makes a
            # learner.
            people = Button("", "LnClose")
            people.setName("accounts")
            people.setAccessibilityText(lang.tr("Accounts"))
            FontImage.setMaterialIcon(people, FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, 4.0)
            people.addActionListener(lambda e: accountsform.show(people.getComponentForm()))
            east.add(people)
        if user is not None and user.learner():
            learn = Button(lang.tr("Learn"), "LnKindTag")
            learn.setName("to-learn")
            FontImage.setMaterialIcon(learn, FontImage.MATERIAL_SCHOOL, 3.0)
            learn.addActionListener(lambda e: nav.switchTo(nav.LEARN))
            east.add(learn)
        else:
            out = Button("", "LnClose")
            out.setName("sign-out")
            out.setAccessibilityText(lang.tr("Sign out"))
            FontImage.setMaterialIcon(out, FontImage.MATERIAL_LOGOUT, 4.0)
            out.addActionListener(lambda e: nav.signOut())
            east.add(out)
        top.add(BorderLayout.EAST, BorderLayout.centerAbsolute(east))
        return top

    def _fill(self, studio):
        from lingo.studio import courseeditor, livescheduler
        page = self._page
        f = self._form
        page.removeAll()
        page.add(self._head())
        earnings = Container(BorderLayout())
        earnings.setUIID("LnHeroCard")
        earnings.setName("earnings")
        words = Container(BoxLayout.y())
        words.add(Label(lang.tr("YOUR EARNINGS"), "LnHeroKicker"))
        words.add(Label(kit.amount(studio.earningsCents()), "LnDashTitle"))
        words.add(Label(lang.tr("{0} learners in your courses", str(studio.learners())), "LnDashText"))
        earnings.add(BorderLayout.CENTER, words)
        earnings.add(BorderLayout.EAST,
                     BorderLayout.centerAbsolute(kit.glyph(FontImage.MATERIAL_SAVINGS, "LnGoalRing", 9.0)))
        page.add(earnings)
        published = 0
        for c in studio.courses():
            if c.published():
                published += 1
        numbers = Container(GridLayout(1, 3))
        numbers.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        numbers.getAllStyles().setPadding(0, 0, 5, 5)
        numbers.add(_stat(str(published), lang.tr("Published")))
        numbers.add(_stat(str(len(studio.courses()) - published), lang.tr("Drafts")))
        numbers.add(_stat(str(len(studio.sessions())), lang.tr("Live classes")))
        page.add(numbers)
        page.add(kit.section("Courses", "New", lambda: courseeditor.create(f)))
        if len(studio.courses()) == 0:
            page.add(ui.empty(FontImage.MATERIAL_VIDEO_LIBRARY, lang.tr("Teach what you know"),
                              lang.tr("Make a course of videos, phrases and conversations.")))
        for c in studio.courses():
            row = Container(BorderLayout())
            row.setUIID("LnLiveCard")
            cover = Label(Languages.code(c.language()), kit.cover(c.accent()))
            coverBox = BorderLayout.centerAbsolute(cover)
            coverBox.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
            coverBox.getAllStyles().setPaddingRight(3)
            row.add(BorderLayout.WEST, coverBox)
            text = Container(BoxLayout.y())
            tags = Container(BoxLayout.x())
            tags.add(Label(lang.tr("Published") if c.published() else lang.tr("Draft"),
                           "LnKindTag" if c.published() else "LnDraftTag"))
            text.add(tags)
            text.add(ui.text(c.title(), "LnStepTitle"))
            text.add(ui.text(lang.tr("{0} lessons", str(c.lessons())) + ui.DOT
                             + lang.tr("{0} learners", str(c.learners())) + ui.DOT + kit.money(c.priceCents()),
                             "LnStepMeta"))
            row.add(BorderLayout.CENTER, text)
            ui.tap(row, "edit-" + c.id(), _editor(courseeditor, c.id(), f))
            page.add(row)
        page.add(kit.section("Live classes", "Schedule", lambda: livescheduler.show(f)))
        for s in studio.sessions():
            page.add(self._session(s))
        if len(studio.sessions()) == 0:
            page.add(ui.text(lang.tr("Teach a small group on video. Learners book seats, free or paid."),
                             "LnScreenText"))
        pad = Label(" ")
        pad.setPreferredH(CN.convertToPixels(20))
        page.add(pad)
        page.revalidate()

    def _session(self, s):
        from lingo.learn import livetab
        from lingo.live import liveroom
        f = self._form
        card = livetab.card(f, s)
        action = None
        if s.state() == "scheduled":
            start = Button(lang.tr("Go live"), "LnLiveBadge")
            start.setName("start-" + s.id())
            start.addActionListener(lambda e: api.studio().start(s.id(), Net.to(
                lambda live: liveroom.enter(live, f), ui.fail)))
            action = start
        elif s.state() == "live":
            end = Button(lang.tr("End"), "LnDraftTag")
            end.setName("end-" + s.id())
            end.addActionListener(lambda e: api.studio().end(s.id(), Net.to(lambda ended: self.load(), ui.fail)))
            join = Button(lang.tr("Join"), "LnLiveBadge")
            join.setName("join-" + s.id())
            join.addActionListener(lambda e: liveroom.enter(s, f))
            action = BoxLayout.encloseY(join, end)
        if action is not None:
            old = card.getLayout().getEast()
            if old is not None:
                old.remove()
            card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(action))
        return card


def _editor(courseeditor, id, f):
    return lambda e: courseeditor.edit(id, f)


def _stat(value, label):
    c = Container(BoxLayout.y())
    c.setUIID("LnStudioStat")
    c.add(Label(value, "LnProfileValue"))
    c.add(Label(label, "LnProfileLabel"))
    return c
