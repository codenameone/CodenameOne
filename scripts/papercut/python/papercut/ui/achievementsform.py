"""Goals, worked out by the server from the runs it accepted, so they cannot
be unlocked by a run it refused."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from papercut.net import api
from papercut.ui import ui


def show():
    from papercut.ui import nav
    f = ui.form("Achievements", "achievements")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    lst = Container(BoxLayout.y())
    f.add(lst)
    api.progress().achievements(Net.to(lambda rows: ui.later(lambda: _fill(lst, rows)), ui.failed))
    f.show()


def _fill(lst, rows):
    for a in rows:
        row = Container(BorderLayout(), "RowMe" if a.unlocked() else "Row")
        icon = Label("", "Accent")
        FontImage.setMaterialIcon(icon, FontImage.MATERIAL_EMOJI_EVENTS if a.unlocked()
                                  else FontImage.MATERIAL_LOCK_OUTLINE, 5)
        row.add(BorderLayout.WEST, icon)
        text = BoxLayout.encloseY(Label(a.name()), Label(a.description(), "Muted"))
        row.add(BorderLayout.CENTER, text)
        if not a.unlocked() and a.goal() > 0:
            row.add(BorderLayout.SOUTH, ui.bar(int(min(a.progress(), a.goal())), int(a.goal()), 0xd4483c))
        lst.add(row)
    lst.revalidate()
