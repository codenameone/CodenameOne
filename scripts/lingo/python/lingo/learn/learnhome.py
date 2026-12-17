"""The learner's home: four tabs -- Today, Courses, Live and Me -- under one
bar. Today is the dashboard: the streak, the day's goal as a ring, the course
to carry on with, the week, and what is live soon."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.plaf import Style
from java.java.lang import System
from java.java.util import Calendar, Date

from lingo.learn import kit
from lingo.live import livechannel
from lingo.net import api, session
from lingo.ui import lang, nav, ui

TODAY = "today"
COURSES = "courses"
LIVE = "live"
ME = "me"
_TABS = [TODAY, COURSES, LIVE, ME]
_TAB_NAMES = ["Today", "Courses", "Live", "Me"]
_TAB_ICONS = [FontImage.MATERIAL_HOME, FontImage.MATERIAL_SCHOOL, FontImage.MATERIAL_SENSORS,
              FontImage.MATERIAL_PERSON]

_current = None
# Kept across a rebuild: a change of theme or language builds the home screen
# again, and should not move the learner off the tab they were on.
_tab = TODAY
# The newest numbers, for the screens that show them.
stats = None
courses = []


def showTab(tab):
    """Back to the home screen, on ``tab``, refreshed: after a lesson, a
    purchase, a certificate."""
    if _current is None or not nav.isHome(_current.form()):
        nav.home()
        return
    _current.select(tab)
    _current.form().showBack()


def forget():
    """Signing out: the next person starts on Today, with nothing of the last
    one's numbers."""
    global _tab, stats, courses
    _tab = TODAY
    stats = None
    courses = []


def homeForm():
    return None if _current is None else _current.form()


class _Listener(livechannel.Adapter):
    def __init__(self, home):
        self._home = home

    def sessionChanged(self, id, state):
        if nav.isHome(self._home.form()) and (_tab == LIVE or _tab == TODAY):
            self._home.select(_tab)


class LearnHome:
    def __init__(self):
        self._form = None
        self._tabs = []
        self._shown = None

    def start(self):
        global _current
        _current = self
        f = ui.form("", "LearnHome")
        self._form = f
        f.getToolbar().hideToolbar()
        f.setUIID("LnCanvas")
        f.getContentPane().setUIID("LnCanvas")
        bar = Container(GridLayout(1, len(_TABS)))
        bar.setUIID("LnTabBar")
        bar.setSafeArea(True)
        for i in range(len(_TABS)):
            b = Button(lang.tr(_TAB_NAMES[i]), "LnTab")
            b.setName("tab-" + _TABS[i])
            FontImage.setMaterialIcon(b, _TAB_ICONS[i], 3.8)
            b.setTextPosition(Component.BOTTOM)
            b.setGap(CN.convertToPixels(0.4))
            b.addActionListener(self._selector(_TABS[i]))
            self._tabs.append(b)
            bar.add(b)
        f.add(BorderLayout.SOUTH, bar)
        livechannel.listen(_Listener(self))
        self.select(_tab)

    def _selector(self, id):
        return lambda e: self.select(id)

    def form(self):
        return self._form

    def select(self, id):
        global _tab
        _tab = id
        for i in range(len(_TABS)):
            self._tabs[i].setUIID("LnTabOn" if _TABS[i] == id else "LnTab")
            FontImage.setMaterialIcon(self._tabs[i], _TAB_ICONS[i], 3.8)
        if id == COURSES:
            from lingo.learn import catalogtab
            nxt = catalogtab.build(self._form)
        elif id == LIVE:
            from lingo.learn import livetab
            nxt = livetab.build(self._form)
        elif id == ME:
            from lingo.learn import metab
            nxt = metab.build(self._form)
        else:
            nxt = self._today()
        if self._shown is not None:
            self._shown.remove()
        self._shown = nxt
        self._form.add(BorderLayout.CENTER, nxt)
        self._form.revalidate()

    # ------------------------------------------------------------- today

    def _today(self):
        page = Container(BoxLayout.y())
        page.setUIID("LnCanvas")
        page.setScrollableY(True)
        page.setScrollVisible(False)
        page.setSafeArea(True)
        page.setName("today")
        page.add(self._top())
        page.add(Skeleton(4, "LnSkeleton"))

        def gotStats(s):
            global stats
            stats = s

            def gotCourses(found):
                global courses
                courses = found
                self._fill(page, s, found)

            api.learn().courses(Net.to(gotCourses, ui.fail))

        api.learn().stats(Net.to(gotStats, ui.failed(page, lambda: self.select(TODAY))))
        ui.pull(page, lambda: self.select(TODAY))
        return page

    def _top(self):
        user = session.user()
        name = "" if user is None else first(user.displayName())
        top = Container(BorderLayout())
        top.setUIID("LnHomeTop")
        words = Container(BoxLayout.y())
        words.add(ui.text(lang.tr(_greeting()) + (", " + name if name else ""), "LnHello"))
        words.add(Label(lang.tr("Ready for today's practice?"), "LnHelloSub"))
        top.add(BorderLayout.CENTER, words)
        top.setName("home-top")
        return top

    def _fill(self, page, s, found):
        from lingo.learn import achievementsform, leaderboardform, livetab, metab
        page.removeAll()
        top = self._top()
        chips = Container(BoxLayout.x())
        streak = kit.pill(FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT, str(s.streak()), "LnStreakChip")
        streak.setName("streak")
        chips.add(streak)
        chips.add(kit.pill(FontImage.MATERIAL_BOLT, str(s.xp()), "LnXpChip"))
        # Above the greeting, not beside it: a name and two numbers do not
        # share a phone's width without one of them being cut.
        top.add(BorderLayout.NORTH, BorderLayout.east(chips))
        page.add(top)
        page.add(self._hero(s, found))
        page.add(self._week(s))
        mine = [c for c in found if c.enrolled()]
        discover = [c for c in found if not c.enrolled()]
        if mine:
            page.add(kit.section("Your courses", "All", lambda: self.select(COURSES)))
            page.add(self._row(mine))
        if discover:
            page.add(kit.section("Discover" if mine else "Start learning", "Browse", lambda: self.select(COURSES)))
            page.add(self._row(discover))
        page.add(kit.section("Live soon", "See all", lambda: self.select(LIVE)))
        live = Container(BoxLayout.y())
        page.add(live)
        f = self._form

        def gotSessions(sessions):
            shown = 0
            for s2 in sessions:
                if s2.state() != "ended" and shown < 2:
                    live.add(livetab.card(f, s2))
                    shown += 1
            if shown == 0:
                live.add(ui.text(lang.tr("No live classes are scheduled yet."), "LnScreenText"))
            page.revalidate()

        api.community().sessions(Net.to(gotSessions, lambda status, message: None))
        more = Container(GridLayout(1, 2))
        more.add(metab.tile(FontImage.MATERIAL_EMOJI_EVENTS, str(s.level()), "Level", "home-badges",
                            lambda: achievementsform.show(f)))
        more.add(metab.tile(FontImage.MATERIAL_LEADERBOARD, lang.tr("This week"), "Leaderboard", "home-board",
                            lambda: leaderboardform.show(f)))
        wrap = Container(BoxLayout.y())
        wrap.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        wrap.getAllStyles().setPadding(4, 4, 8, 8)
        wrap.add(more)
        page.add(kit.section("Progress", None, None))
        page.add(wrap)
        page.revalidate()

    def _hero(self, s, found):
        """The day's goal, and the lesson to do next."""
        from lingo.learn import courseform
        nxt = nextCourse(found)
        card = Container(BorderLayout())
        card.setUIID("LnHeroCard")
        card.setName("hero")
        words = Container(BoxLayout.y())
        f = self._form
        if nxt is not None:
            words.add(Label(lang.tr("CONTINUE"), "LnHeroKicker"))
            words.add(ui.text(nxt.title(), "LnContinueTitle"))
            words.add(Label(lang.tr("Lesson {0} of {1}", str(min(nxt.lessons(), nxt.completedLessons() + 1)),
                                    str(nxt.lessons())), "LnDashText"))
            go = Button(lang.tr("Practice now"), "LnHeroButton")
            course = nxt.id()
            go.addActionListener(lambda e: courseform.continueCourse(course, f))
        else:
            words.add(Label(lang.tr("WELCOME"), "LnHeroKicker"))
            words.add(ui.text(lang.tr("Pick your first course"), "LnDashTitle"))
            words.add(ui.text(lang.tr("An AI tutor that listens, on your phone."), "LnDashText"))
            go = Button(lang.tr("Browse courses"), "LnHeroButton")
            go.addActionListener(lambda e: self.select(COURSES))
        FontImage.setMaterialIcon(go, FontImage.MATERIAL_PLAY_ARROW, 3.4)
        go.setName("practice")
        card.add(BorderLayout.CENTER, words)
        # Under both columns, so the label never competes with the ring.
        foot = BorderLayout.west(go)
        foot.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        foot.getAllStyles().setPaddingTop(3)
        card.add(BorderLayout.SOUTH, foot)
        goal = max(1, s.dailyGoal())
        ring = kit.Ring("LnGoalRing", "LnGoalTrack", 17.0, min(1.0, s.todayXp() / goal),
                        str(min(s.todayXp(), goal)) + "/" + str(goal))
        ring.setName("goal")
        side = Container(BoxLayout.y())
        side.add(ring)
        side.add(Label(lang.tr("Goal met!") if s.todayXp() >= goal else lang.tr("XP today"), "LnGoalCaption"))
        card.add(BorderLayout.EAST, BorderLayout.centerAbsolute(side))
        return card

    def _week(self, s):
        """The week's streak, a dot a day ending today."""
        panel = Container(BoxLayout.y())
        panel.setUIID("LnBlock")
        days = Container(GridLayout(1, 7))
        names = ["S", "M", "T", "W", "T", "F", "S"]
        now = System.currentTimeMillis()
        cal = Calendar.getInstance()
        week = s.week()
        for back in range(6, -1, -1):
            cal.setTime(Date(now - back * 86400000))
            dow = cal.get(Calendar.DAY_OF_WEEK) - 1
            index = 6 - back
            done = week is not None and index < len(week) and week[index] > 0
            day = Container(BoxLayout.y())
            if done:
                uiid = "LnWeekDotDone"
                icon = FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT
            elif back == 0:
                uiid = "LnWeekDotToday"
                icon = FontImage.MATERIAL_RADIO_BUTTON_CHECKED
            else:
                uiid = "LnWeekDot"
                icon = FontImage.MATERIAL_CIRCLE
            day.add(kit.glyph(icon, uiid, 4.4))
            day.add(Label(names[dow], "LnWeekDay"))
            days.add(day)
        panel.add(days)
        if s.streak() == 0:
            note = lang.tr("Do a lesson today to start a streak.")
        elif s.streak() == 1:
            note = lang.tr("1 day streak. Come back tomorrow!")
        else:
            note = lang.tr("{0} day streak. Best: {1}.", str(s.streak()), str(s.bestStreak()))
        if s.freezes() > 0:
            note += ui.DOT + lang.tr("{0} freezes", str(s.freezes()))
        panel.add(ui.text(note, "LnWeekNote"))
        panel.setName("week")
        return panel

    def _row(self, found):
        from lingo.learn import courseform
        row = Container(BoxLayout.x())
        row.setUIID("LnScrollX")
        row.setScrollableX(True)
        row.setScrollVisible(False)
        f = self._form
        for c in found:
            row.add(kit.courseCard(c, 46.0, _opener(courseform, c.id(), f)))
        return row


def _opener(courseform, id, f):
    return lambda: courseform.show(id, f)


def nextCourse(found):
    best = None
    for c in found:
        if c.enrolled() and c.completedLessons() < c.lessons():
            if best is None or c.completedLessons() > best.completedLessons():
                best = c
    return best


def _greeting():
    hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    if hour < 12:
        return "Good morning"
    return "Good afternoon" if hour < 18 else "Good evening"


def first(name):
    if name is None:
        return ""
    space = name.find(" ")
    return name[:space] if space > 0 else name
