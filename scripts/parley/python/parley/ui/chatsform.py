"""The home screen of a person who is chatting: every conversation, newest first."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import FloatingActionButton
from java.com.codename1.ui import (Button, CN, Command, Component, Container, Dialog, FontImage, Label,
                                   TextField)
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.parley.api import ConversationFlagsDto

from parley.chat import messenger
from parley.net import api, session
from parley.store import store
from parley.ui import nav, ui


class ChatsForm:
    def __init__(self):
        self._form = None
        self.items = None
        self.search = None
        self.archived = False

    def form(self):
        return self._form

    def start(self):
        from parley.ui import callsform, newchatform, nav as _nav, settingsform
        form = ui.form("Parley", "Chats")
        self._form = form
        toolbar = form.getToolbar()

        def toggleSearch(e):
            self.search.setVisible(not self.search.isVisible())
            self.search.setHidden(not self.search.isVisible())
            if self.search.isVisible():
                self.search.startEditingAsync()
            else:
                self.search.setText("")
                self.rebuild()
            form.revalidate()

        toolbar.addMaterialCommandToRightBar("", FontImage.MATERIAL_SEARCH, toggleSearch)
        # The console heads an admin's menu: it is what they open the app for.
        user = session.user()
        if user is not None and user.admin():
            toolbar.addMaterialCommandToOverflowMenu("Admin console", FontImage.MATERIAL_ADMIN_PANEL_SETTINGS,
                                                     lambda e: nav.switchTo(nav.ADMIN))
        toolbar.addMaterialCommandToOverflowMenu("New group", FontImage.MATERIAL_GROUP_ADD,
                                                 lambda e: newchatform.group(form))
        toolbar.addMaterialCommandToOverflowMenu("Join with a link", FontImage.MATERIAL_LINK,
                                                 lambda e: self.join())
        toolbar.addMaterialCommandToOverflowMenu("Calls", FontImage.MATERIAL_CALL,
                                                 lambda e: callsform.show(form))
        toolbar.addMaterialCommandToOverflowMenu("Settings", FontImage.MATERIAL_SETTINGS,
                                                 lambda e: settingsform.show(form))
        self.search = TextField("", "Search", 20, TextField.ANY)
        self.search.setUIID("PlSearchField")
        self.search.setName("search")
        self.search.setVisible(False)
        self.search.setHidden(True)
        self.search.addDataChangedListener(lambda type_, index: self.rebuild())
        self.items = Container(BoxLayout.y())
        self.items.setScrollableY(True)
        self.items.setName("chats")

        def refresh():
            messenger.refreshConversations()
            messenger.sync()

        ui.pull(self.items, refresh)
        form.add(BorderLayout.NORTH, BoxLayout.encloseY(self.search))
        form.add(BorderLayout.CENTER, self.items)
        fab = FloatingActionButton.createFAB(FontImage.MATERIAL_CHAT)
        fab.setName("newChat")
        fab.addActionListener(lambda e: newchatform.direct(form))
        fab.bindFabToContainer(form.getContentPane())
        self._listener = self.changed

        def shown(e):
            store.listen(self._listener)
            self.rebuild()

        form.addShowListener(shown)
        self.rebuild()

    def changed(self, conversationId):
        if not nav.isHome(self._form):
            store.unlisten(self._listener)
            return
        if CN.getCurrentForm() is not None and CN.getCurrentForm().equals(self._form):
            self.rebuild()

    def rebuild(self):
        self.items.removeAll()
        filter_ = self.search.getText().strip()
        ids = store.ids(self.archived)
        if self.archived:
            def unarchive(e):
                self.archived = False
                self.rebuild()

            self.items.add(ui.tap(ui.row(FontImage.MATERIAL_ARROW_BACK, "Back to chats", None, None),
                                  "unarchived", unarchive))
        elif len(store.ids(True)) > 0:
            def archive(e):
                self.archived = True
                self.rebuild()

            self.items.add(ui.tap(ui.row(FontImage.MATERIAL_ARCHIVE, "Archived", str(len(store.ids(True))), None),
                                  "archived", archive))
        shown = 0
        for each in ids:
            title = store.title(each)
            if filter_ and not _contains(title, filter_) and not _contains(store.lastText(each), filter_):
                continue
            self.items.add(self._row(each, title))
            shown += 1
        if shown == 0:
            self.items.add(ui.empty(FontImage.MATERIAL_FORUM, "Nothing matches" if filter_ else "No chats yet",
                                    None if filter_ else "Start one with the button below."))
        self.items.revalidate()

    def _row(self, conversationId, title):
        from parley.ui import chatform
        row = Container(BorderLayout())
        row.setUIID("PlChatRow")
        avatar = ui.avatar(title)
        if store.kind(conversationId) != "DIRECT":
            FontImage.setMaterialIcon(avatar, FontImage.MATERIAL_GROUP, 3.4)
            avatar.setText("")
        name = Label(title, "PlChatTitle")
        preview = store.lastText(conversationId)
        if preview is None or len(preview.strip()) == 0:
            # An empty second line reads as a broken row.
            preview = "No messages yet"
        typing = messenger.typists(conversationId)
        last = Label("typing..." if len(typing) > 0 else preview, "PlChatPreview")
        time_ = Label(ui.listTime(store.lastAt(conversationId)), "PlChatTime")
        right = BoxLayout.encloseY(time_)
        unread = store.unread(conversationId)
        if unread > 0:
            badge = Label(str(unread), "PlUnread")
            badge.setName("unread-" + conversationId)
            right.add(BoxLayout.encloseXRight(badge))
        elif store.flag(conversationId, "pinned"):
            pin = Label("", "PlChatTime")
            FontImage.setMaterialIcon(pin, FontImage.MATERIAL_PUSH_PIN, 2.6)
            right.add(BoxLayout.encloseXRight(pin))
        if store.flag(conversationId, "muted"):
            muted = Label("", "PlChatTime")
            FontImage.setMaterialIcon(muted, FontImage.MATERIAL_VOLUME_OFF, 2.6)
            name.setIcon(muted.getIcon())
            name.setTextPosition(Component.LEFT)
        row.add(BorderLayout.WEST, avatar)
        row.add(BorderLayout.CENTER, BoxLayout.encloseY(name, last))
        row.add(BorderLayout.EAST, right)
        lead = Button()
        lead.setName("chat-" + store.title(conversationId))
        lead.addActionListener(lambda e: chatform.show(conversationId, self._form))
        lead.addLongPressListener(lambda e: self.options(conversationId))
        row.add(BorderLayout.SOUTH, lead)
        lead.setHidden(True)
        row.setLeadComponent(lead)
        return row

    def options(self, conversationId):
        row = store.conversation(conversationId)
        if row is None:
            return
        sheet = Dialog(store.title(conversationId), BoxLayout(BoxLayout.Y_AXIS))

        def choose(then):
            def run(e):
                sheet.dispose()
                then()
            return run

        sheet.add(ui.action(FontImage.MATERIAL_PUSH_PIN, "Unpin" if row.pinned() else "Pin", "pin",
                            choose(lambda: _flags(row, row.muted(), row.archived(), not row.pinned()))))
        sheet.add(ui.action(FontImage.MATERIAL_VOLUME_OFF, "Unmute" if row.muted() else "Mute", "mute",
                            choose(lambda: _flags(row, not row.muted(), row.archived(), row.pinned()))))
        sheet.add(ui.action(FontImage.MATERIAL_ARCHIVE, "Unarchive" if row.archived() else "Archive", "archive",
                            choose(lambda: _flags(row, row.muted(), not row.archived(), row.pinned()))))
        sheet.add(ui.action(FontImage.MATERIAL_DELETE_SWEEP, "Clear history on this phone", "clear",
                            choose(lambda: store.wipe(conversationId))))
        sheet.setDisposeWhenPointerOutOfBounds(True)
        sheet.showPopupDialog(self.items)

    def join(self):
        from parley.ui import chatform
        code = TextField("", "Invite link or code", 30, TextField.ANY)
        if Dialog.show("Join a group", code, Command("Cancel"), Command("Join")).getCommandName() == "Join":
            text = code.getText().strip()
            slash = text.rfind("/")
            invite = text[slash + 1:] if slash >= 0 else text
            if len(invite) == 0:
                return

            def joined(row):
                store.conversation(row, True)
                chatform.show(row.id(), self._form)

            api.conversations().join(invite, Net.to(joined, ui.fail))


def _contains(text, part):
    # Case is ignored without folding the locale: see CLAUDE.md on toLowerCase.
    return text is not None and _indexIgnoringCase(text, part) >= 0


def _indexIgnoringCase(text, part):
    n = len(part)
    for i in range(len(text) - n + 1):
        if text[i:i + n].casefold() == part.casefold():
            return i
    return -1


def _flags(row, muted, archived, pinned):
    api.conversations().flags(row.id(), ConversationFlagsDto(muted, archived, pinned),
                              Net.to(lambda fresh: store.conversation(fresh, True), ui.fail))
