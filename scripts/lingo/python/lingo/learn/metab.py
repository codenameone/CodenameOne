"""The learner's own page: who they are, their numbers, and the way to
everything that is theirs -- badges, certificates, purchases, the AI tutor's
model, settings."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.plaf import Style

from lingo.ai import tutors
from lingo.learn import kit
from lingo.net import session
from lingo.ui import lang, nav, ui


def build(home):
    from lingo.learn import (accountsform, achievementsform, certificatesform, learnhome, leaderboardform,
                             tutorform, walletform)
    from lingo.ui import profileform, settingsform
    page = Container(BoxLayout.y())
    page.setUIID("LnCanvas")
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setSafeArea(True)
    page.setName("me")
    user = session.user()
    head = Container(BorderLayout())
    head.setUIID("LnHomeTop")
    head.add(BorderLayout.WEST, ui.avatar("" if user is None else user.displayName()))
    words = Container(BoxLayout.y())
    words.add(Label("" if user is None else user.displayName(), "LnHello"))
    s = learnhome.stats
    if s is not None:
        chips = Container(BoxLayout.x())
        chips.add(Label(lang.tr("Level {0}", str(s.level())), "LnKindTag"))
        if s.pro():
            chips.add(Label("PRO", "LnProChip"))
        words.add(chips)
    head.add(BorderLayout.CENTER, words)
    page.add(head)
    if s is not None:
        grid = Container(GridLayout(2, 2))
        # Lined up with the panels below, whose margin is 4 mm: the tiles
        # bring 1.2 mm of their own, so about 2.8 mm more.
        grid.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        grid.getAllStyles().setPadding(3, 3, 3, 3)
        grid.add(tile(FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT, str(s.streak()), "Day streak", "me-streak", None))
        grid.add(tile(FontImage.MATERIAL_BOLT, str(s.xp()), "Total XP", "me-xp", None))
        grid.add(tile(FontImage.MATERIAL_MENU_BOOK, str(s.lessonsDone()), "Lessons", "me-lessons", None))
        grid.add(tile(FontImage.MATERIAL_SCHEDULE, ui.duration(s.minutes()), "Practised", "me-minutes", None))
        page.add(grid)
    found = Container(BoxLayout.y())
    found.setUIID("LnBlock")
    _add(found, FontImage.MATERIAL_EMOJI_EVENTS, "Achievements", "Badges and your level", "me-badges",
         lambda: achievementsform.show(home))
    _add(found, FontImage.MATERIAL_LEADERBOARD, "Leaderboard", "See who is practising most", "me-board",
         lambda: leaderboardform.show(home))
    _add(found, FontImage.MATERIAL_WORKSPACE_PREMIUM, "Certificates", "Signed proof of every course you finish",
         "me-certificates", lambda: certificatesform.show(home))
    _add(found, FontImage.MATERIAL_AUTO_AWESOME, "AI tutor", tutors.describe(tutors.engine().kind()), "me-tutor",
         lambda: tutorform.show(home))
    _add(found, FontImage.MATERIAL_WORKSPACE_PREMIUM, "Lingo Pro" if s is not None and s.pro() else "Go Pro",
         "Unlimited conversations and streak freezes", "me-pro", lambda: walletform.pro(home))
    _add(found, FontImage.MATERIAL_RECEIPT_LONG, "Purchases", "Courses, classes and tips", "me-wallet",
         lambda: walletform.show(home))
    page.add(found)
    account = Container(BoxLayout.y())
    account.setUIID("LnBlock")
    if user is not None and (user.creator() or user.admin()):
        _add(account, FontImage.MATERIAL_VIDEO_CAMERA_FRONT, "Creator studio", "Your courses, classes and earnings",
             "me-studio", lambda: nav.switchTo(nav.STUDIO))
    if user is not None and user.admin():
        _add(account, FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, "Accounts", "Who can sign in, and who teaches",
             "me-accounts", lambda: accountsform.show(home))
    _add(account, FontImage.MATERIAL_PERSON, "Profile", "Your name and language", "me-profile",
         lambda: profileform.show(home, lambda: learnhome.showTab(learnhome.ME)))
    _add(account, FontImage.MATERIAL_SETTINGS, "Settings", "Reminders, theme, privacy", "me-settings",
         lambda: settingsform.show(home))
    _add(account, FontImage.MATERIAL_LOGOUT, "Sign out", None, "sign-out", nav.signOut)
    page.add(account)
    return page


def _add(target, icon, title, detail, name, open_):
    r = ui.row(icon, lang.tr(title), None if detail is None else lang.tr(detail),
               kit.glyph(FontImage.MATERIAL_CHEVRON_RIGHT, "LnStepMeta", 4.0))
    ui.tap(r, name, lambda e: open_())
    target.add(r)


def tile(icon, value, label, name, open_):
    """A square with an icon, a number and what it counts."""
    t = Container(BoxLayout.y())
    t.setUIID("LnProfileTile")
    t.add(BorderLayout.west(kit.glyph(icon, "LnProfileIcon", 4.0)))
    t.add(Label(value, "LnProfileValue"))
    t.add(Label(lang.tr(label), "LnProfileLabel"))
    if open_ is None:
        t.setName(name)
        return t
    wrap = Container(BorderLayout())
    wrap.add(BorderLayout.CENTER, t)
    ui.tap(wrap, name, lambda e: open_())
    return wrap
