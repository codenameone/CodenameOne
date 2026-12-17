"""The badges: earned ones in gold, the rest grey with how far along they
are. The server decides what was earned; the app only shows it."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, GridLayout
from java.com.codename1.ui.plaf import Style

from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui


def show(previous):
    f = ui.form(lang.tr("Achievements"), "Achievements")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setUIID("LnCanvas")
    page.add(Skeleton(4, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()

    def gotStats(stats):
        def gotBadges(found):
            page.removeAll()
            page.add(_level(stats))
            earned = 0
            for a in found:
                if a.unlocked():
                    earned += 1
            page.add(kit.section(lang.tr("{0} of {1} badges", str(earned), str(len(found))), None, None))
            grid = Container(GridLayout(2))
            grid.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
            grid.getAllStyles().setPadding(0, 8, 3, 3)
            for a in found:
                grid.add(_tile(a))
            page.add(grid)
            page.revalidate()

        api.learn().achievements(Net.to(gotBadges, ui.failed(page, None)))

    api.learn().stats(Net.to(gotStats, ui.failed(page, None)))


def _level(s):
    card = Container(BorderLayout())
    card.setUIID("LnHeroCard")
    words = Container(BoxLayout.y())
    words.add(Label(lang.tr("LEVEL {0}", str(s.level())), "LnHeroKicker"))
    words.add(Label(lang.tr("{0} XP", str(s.xp())), "LnDashTitle"))
    # levelXp is how far into this level the learner is, nextLevelXp how much
    # the level holds.
    into = s.levelXp()
    span = max(1, s.nextLevelXp())
    words.add(Label(lang.tr("{0} XP to level {1}", str(max(0, span - into)), str(s.level() + 1)), "LnDashText"))
    card.add(BorderLayout.CENTER, words)
    card.add(BorderLayout.EAST, kit.Ring("LnGoalRing", "LnGoalTrack", 16.0, into / span, str(s.level())))
    card.setName("level")
    return card


def _tile(a):
    t = Container(BoxLayout.y())
    t.setUIID("LnBadgeTile")
    t.setName("badge-" + a.id())
    t.add(BorderLayout.centerAbsolute(kit.glyph(icon(a.icon()), "LnBadgeIcon" if a.unlocked()
                                                else "LnBadgeIconLocked", 5.4)))
    t.add(ui.text(a.title(), "LnBadgeName"))
    if a.unlocked():
        t.add(ui.text(a.description(), "LnBadgeText"))
    else:
        t.add(Label(str(min(a.progress(), a.goal())) + " / " + str(a.goal()), "LnBadgeText"))
        t.add(kit.Bar("LnBarGold", 0.0 if a.goal() <= 0 else min(1.0, a.progress() / a.goal())))
    return t


_ICONS = {
    "record_voice_over": FontImage.MATERIAL_RECORD_VOICE_OVER,
    "local_fire_department": FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT,
    "graphic_eq": FontImage.MATERIAL_GRAPHIC_EQ,
    "forum": FontImage.MATERIAL_FORUM,
    "menu_book": FontImage.MATERIAL_MENU_BOOK,
    "bolt": FontImage.MATERIAL_BOLT,
    "workspace_premium": FontImage.MATERIAL_WORKSPACE_PREMIUM,
    "translate": FontImage.MATERIAL_TRANSLATE,
    "volunteer_activism": FontImage.MATERIAL_VOLUNTEER_ACTIVISM,
}


def icon(name):
    """The material icon a badge names."""
    return _ICONS.get(name, FontImage.MATERIAL_STAR)
