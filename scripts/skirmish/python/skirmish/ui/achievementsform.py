"""The trophy room: every achievement, how far along each one is."""
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from skirmish.ui import nav, rewards, ui


def show():
    f = ui.form("Trophy room", "achievements")
    ui.back(f, nav.home)
    col = ui.column()
    f.add(ui.centeredColumn(col))

    def loaded():
        p = rewards.progress()
        if p is None:
            col.add(ui.label("Could not load your progress.", "Empty"))
        else:
            done = sum(1 for a in p.achievements() if a.unlocked())
            col.add(ui.label(str(done) + " of " + str(p.achievements().size()) + " unlocked", "ArenaName"))
            for a in p.achievements():
                col.add(_row(a))
        f.revalidate()

    rewards.refresh(loaded)
    f.show()


def _row(a):
    c = Container(BorderLayout())
    c.setUIID("AchievementRow" if a.unlocked() else "AchievementLocked")
    c.setName("achievement-" + a.id())
    icon = Label("", "Container")
    icon.setIcon(FontImage.createMaterial(FontImage.MATERIAL_MILITARY_TECH if a.unlocked() else FontImage.MATERIAL_LOCK,
                                          "RewardAchievement" if a.unlocked() else "XpText", 7.0))
    c.add(BorderLayout.WEST, icon)
    text = Container(BoxLayout.y())
    text.add(Label(a.title(), "QuestTitle"))
    text.add(Label(a.detail(), "XpText"))
    bar = Container(BorderLayout())
    bar.add(BorderLayout.CENTER, ui.bar(a.progress(), a.goal(), 0xffd34d if a.unlocked() else 0x7a849e))
    bar.add(BorderLayout.EAST, Label(" " + str(a.progress()) + "/" + str(a.goal()), "XpText"))
    text.add(bar)
    c.add(BorderLayout.CENTER, text)
    return c
