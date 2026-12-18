"""The network's groups: the ones to join, the ones joined, and a way to start
one."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.plaza.api import NewGroupDto

from plaza.feed import feedscreen, network
from plaza.net import api
from plaza.ui import lang, ui


class GroupsForm:
    def __init__(self, previous):
        self._form = ui.form(network.groupName(), "Groups")
        self._list = ui.list("groups")
        ui.back(self._form, previous)
        top = Container(BoxLayout.y())
        top.setUIID("PzPage")
        top.add(ui.secondary("New", "new-group", lambda e: self._create()))
        self._form.add(BorderLayout.NORTH, top)
        self._form.add(BorderLayout.CENTER, self._list)
        ui.pull(self._list, self.load)

    def load(self):
        api.social().groups(Net.to(self._fill, ui.failed(self._list, self.load)))

    def _fill(self, groups):
        lst = self._list
        lst.removeAll()
        for group in groups:
            detail = lang.tr("{0} members", str(group.members()))
            if group.description():
                detail += ui.DOT + group.description()
            if group.joined():
                toggle = ui.secondary("Leave", "leave-" + group.id(), lambda e, group=group: self._change(group, False))
            else:
                toggle = ui.primary("Join", "join-" + group.id(), lambda e, group=group: self._change(group, True))
            row = ui.row(FontImage.MATERIAL_GROUPS, group.name(), detail, toggle)
            lst.add(ui.tap(row, "group-" + group.id(),
                           lambda e, group=group: feedscreen.show(self._form, group.name(), "Group",
                                                                  feedscreen.group(group.id()))))
        if groups.isEmpty():
            lst.add(ui.empty(FontImage.MATERIAL_GROUPS, "Nothing here yet", None))
        lst.revalidate()

    def _change(self, group, join):
        done = lambda changed: self.load()
        if join:
            api.social().join(group.id(), Net.to(done, ui.fail))
        else:
            api.social().leave(group.id(), Net.to(done, ui.fail))

    def _create(self):
        make = ui.form("New", "NewGroup")
        ui.back(make, self._form)
        page = ui.page()
        name = ui.field(page, "Name", "group-name", "")
        about = ui.field(page, "Description", "group-about", "")

        def create(e):
            if len(name.getText().strip()) == 0:
                ui.say("Give it a name")
                return

            def made(g):
                self._form.showBack()
                self.load()

            api.social().createGroup(NewGroupDto(name.getText().strip(), about.getText().strip()),
                                     Net.to(made, ui.fail))

        page.add(ui.primary("Create", "create-group", create))
        make.add(BorderLayout.CENTER, page)
        make.show()


def show(previous):
    screen = GroupsForm(previous)
    screen._form.show()
    screen.load()
