"""Starting a conversation: with one person, with several, or by forwarding a message."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import CheckBox, Container, FontImage, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.parley.api import NewConversationDto
from java.java.util import ArrayList

from parley import telemetry
from parley.chat import messenger
from parley.net import api
from parley.store import store
from parley.ui import lang, ui

_SEARCH_DELAY = 350


def direct(previous):
    from parley.ui import chatform
    form = ui.form("New chat", "NewChat")
    ui.back(form, previous)
    results = ui.itemList("contacts")
    search = _searchField(form, results, lambda contact: _open(previous, contact), None)
    form.add(BorderLayout.NORTH, _wrap(search))
    form.add(BorderLayout.CENTER, results)
    top = Container(BoxLayout.y())
    top.add(ui.tap(ui.row(FontImage.MATERIAL_GROUP_ADD, "New group", None, None), "newGroup",
                   lambda e: group(previous)))
    results.add(top)
    form.show()
    search.startEditingAsync()


def group(previous):
    from parley.ui import chatform
    form = ui.form("New group", "NewGroup")
    ui.back(form, previous)
    picked = {}
    results = ui.itemList("contacts")
    top = ui.page()
    top.setScrollableY(False)
    title = ui.field(top, "Group name", "groupName", "What is it about?")
    chosen = Container(FlowLayout())
    chosen.setName("chosen")
    top.add(chosen)

    def redraw():
        chosen.removeAll()
        for each in picked.values():
            chosen.add(ui.chip(each.displayName(), FontImage.MATERIAL_PERSON))
        form.revalidate()

    def toggled(contact, box):
        if box.isSelected():
            picked[contact.username()] = contact
        else:
            picked.pop(contact.username(), None)
        redraw()

    search = _searchField(form, results, None, toggled)
    top.add(search)
    form.add(BorderLayout.NORTH, top)
    form.add(BorderLayout.CENTER, results)

    def create(e):
        name = title.getText().strip()
        if len(name) == 0:
            ui.say("Give the group a name")
            return
        members = list(picked.keys())

        def created(row):
            store.conversation(row, True)
            telemetry.groupCreated(len(members) + 1)
            chatform.show(row.id(), previous)

        api.conversations().create(NewConversationDto("GROUP", name, members), Net.to(created, ui.fail))

    form.add(BorderLayout.SOUTH, _wrap(ui.primary("Create group", "createGroup", create)))
    form.show()


def forward(previous, message):
    from parley.ui import chatform
    form = ui.form("Forward to", "Forward")
    ui.back(form, previous)
    items = ui.itemList("targets")
    items.removeAll()
    for each in store.ids(False):
        if store.bridged(each):
            continue

        def send(e, each=each):
            if message.media is not None:
                messenger.sendMedia(each, message.kind, message.media, message.text)
            else:
                messenger.sendText(each, message.text, None)
            ui.say("Forwarded")
            chatform.show(each, previous)

        items.add(ui.tap(ui.row(FontImage.MATERIAL_CHAT, store.title(each), None, None), "target-" + each, send))
    form.add(BorderLayout.CENTER, items)
    form.show()


def _open(previous, contact):
    from parley.ui import chatform

    def created(row):
        store.conversation(row, True)
        chatform.show(row.id(), previous)

    api.conversations().create(NewConversationDto("DIRECT", None, [contact.username()]), Net.to(created, ui.fail))


def _wrap(component):
    box = Container(BorderLayout())
    box.setUIID("PlPage")
    box.add(BorderLayout.CENTER, component)
    return box


def _searchField(form, results, picked, toggled):
    search = TextField("", lang.tr("Name, username or phone"), 24, TextField.ANY)
    search.setUIID("PlField")
    search.getHintLabel().setUIID("PlFieldHint")
    search.setName("contactSearch")
    pending = [None]

    def typed(type_, index):
        if pending[0] is not None:
            pending[0].cancel()

        def run():
            query = search.getText().strip()
            if len(query) < 2:
                return

            def found(people):
                if query != search.getText().strip():
                    return
                results.removeAll()
                for each in people:
                    if each.username() == messenger.me() or each.blocked():
                        continue
                    row = ui.row(None, each.displayName(),
                                 each.username() if not each.about() else each.about(), None)
                    row.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(ui.avatar(each.displayName())))
                    if toggled is not None:
                        box = CheckBox()
                        box.setName("pick-" + each.username())
                        box.addActionListener(lambda e, c=each, b=box: toggled(c, b))
                        row.add(BorderLayout.EAST, box)
                        results.add(row)
                    else:
                        results.add(ui.tap(row, "contact-" + each.username(),
                                           lambda e, c=each: picked(c)))
                if results.getComponentCount() == 0:
                    results.add(ui.empty(FontImage.MATERIAL_PERSON_SEARCH, "Nobody by that name", None))
                form.revalidate()

            api.contacts().search(query, Net.to(found, lambda status, message: None))

        pending[0] = UITimer.timer(_SEARCH_DELAY, False, form, run)

    search.addDataChangedListener(typed)
    return search
