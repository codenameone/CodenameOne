"""The people on the Friends board. Adding someone is one way: they appear on
your board, and you on theirs only if they add you back."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.papercut.api import FriendAddDto

from papercut.net import api
from papercut.play import hud
from papercut.ui import ui


def show():
    from papercut.ui import nav
    f = ui.form("Friends", "friends")
    ui.desktopColumn(f)
    ui.back(f, nav.home)
    lst = Container(BoxLayout.y())
    name = TextField("", "Name or username", 20, TextField.ANY)
    name.setName("friendName")

    def added(rows):
        name.setText("")
        fill(lst, rows)

    f.add(ui.panel(name, ui.primary("Add", "addFriend", lambda e: api.friends().add(
        FriendAddDto(name.getText().strip()), Net.to(lambda rows: ui.later(lambda: added(rows)), ui.failed)))))
    f.add(lst)
    api.friends().friends(Net.to(lambda rows: ui.later(lambda: fill(lst, rows)), ui.failed))
    f.show()


def fill(lst, rows):
    lst.removeAll()
    if rows.isEmpty():
        lst.add(Label("No friends on your board yet.", "Muted"))
    for fr in rows:
        row = Container(BorderLayout(), "Row")
        row.add(BorderLayout.CENTER, BoxLayout.encloseY(Label(fr.displayName()),
                                                        Label("best " + hud.format(fr.bestClassic()), "Muted")))
        row.add(BorderLayout.EAST, ui.button("Remove", "Plain", "remove-" + fr.username(),
                                             _remover(lst, fr.username())))
        lst.add(row)
    lst.revalidate()


def _remover(lst, username):
    def remove(e):
        api.friends().remove(FriendAddDto(username),
                             Net.to(lambda after: ui.later(lambda: fill(lst, after)), ui.failed))
    return remove
