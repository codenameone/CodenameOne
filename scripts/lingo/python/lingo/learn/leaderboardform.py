"""Who earned the most experience. Only display names are shown."""
from java.com.codename1.appkit import Net, Skeleton
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from lingo.learn import kit
from lingo.net import api
from lingo.ui import lang, ui


def show(previous):
    f = ui.form(lang.tr("Leaderboard"), "Leaderboard")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setScrollVisible(False)
    page.setUIID("LnCanvas")
    page.setName("leaderboard")
    page.add(Skeleton(6, "LnSkeleton"))
    f.add(BorderLayout.CENTER, page)
    f.show()

    def loaded(found):
        page.removeAll()
        page.add(ui.text(lang.tr("Earn XP in lessons to climb. Keep your streak for bonus freezes."),
                         "LnScreenText"))
        for e in found:
            page.add(_row(e))
        page.revalidate()

    api.learn().leaderboard(Net.to(loaded, ui.failed(page, None)))


def _row(e):
    row = Container(BorderLayout())
    row.setUIID("LnLeaderMe" if e.me() else "LnLeader")
    row.setName("leader-me" if e.me() else "leader-" + str(e.rank()))
    if e.rank() <= 3:
        rank = kit.glyph(FontImage.MATERIAL_MILITARY_TECH, "LnRankTop", 5.0)
        rank.setText(str(e.rank()))
    else:
        rank = Label(str(e.rank()), "LnRank")
    west = BoxLayout.encloseX(rank, ui.avatar(e.displayName()))
    row.add(BorderLayout.WEST, BorderLayout.centerAbsolute(west))
    words = Container(BoxLayout.y())
    words.add(ui.text(lang.tr("{0} (you)", e.displayName()) if e.me() else e.displayName(), "LnStepTitle"))
    words.add(kit.pill(FontImage.MATERIAL_LOCAL_FIRE_DEPARTMENT,
                       lang.tr("1 day") if e.streak() == 1 else lang.tr("{0} days", str(e.streak())), "LnStepMeta"))
    row.add(BorderLayout.CENTER, words)
    row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(Label(str(e.xp()) + " XP", "LnLeaderXp")))
    return row
