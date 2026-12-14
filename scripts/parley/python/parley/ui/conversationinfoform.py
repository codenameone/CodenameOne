"""What a conversation is: its members, its timer, its safety numbers, and what can be done about it."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Container, Display, FontImage
from java.com.codename1.ui.layouts import BorderLayout, FlowLayout
from java.com.codenameone.examples.parley.api import (BridgeRequestDto, ConversationEditDto, MemberChangeDto,
                                                      ReportDto)

from parley import telemetry
from parley.chat import messenger
from parley.crypto import identity, safetynumber, sessions
from parley.net import api
from parley.store import store
from parley.ui import lang, nav, privacyform, ui


def show(conversationId, previous):
    row = store.conversation(conversationId)
    if row is None:
        return
    form = ui.form(row.title(), "ConversationInfo")
    ui.back(form, previous)
    page = ui.page()
    page.setName("info")
    direct = row.kind() == "DIRECT"
    admin = row.myRole() == "OWNER" or row.myRole() == "ADMIN"
    peer = store.peer(conversationId, messenger.me())
    face = ui.avatar(row.title())
    face.setUIID("PlCallAvatar")
    if not direct:
        FontImage.setMaterialIcon(face, FontImage.MATERIAL_GROUP, 9.0)
        face.setText("")
    page.add(FlowLayout.encloseCenter(face))
    page.add(FlowLayout.encloseCenter(ui.label(row.title(), "PlHeading")))
    if row.about() is not None and len(row.about()) > 0:
        page.add(ui.text(row.about(), "PlMuted"))
    ui.section(page, "Disappearing messages")
    page.add(ui.text("New messages vanish from every device this long after they are "
                     "read. Anyone in the chat can still copy or photograph them first.", "PlMuted"))

    def timed(value):
        seconds = int(value)
        _edit(row, row.title(), row.about(), seconds, row.adminsOnly(), lambda: telemetry.timerChanged(seconds))

    timer = ui.choice("timer", privacyform.TIMER_LABELS, privacyform.TIMER_VALUES,
                      str(row.disappearingSeconds()), timed, 3)
    timer.setEnabled(direct or admin)
    page.add(timer)
    if not direct:
        members = row.members()
        count = 0 if members is None else members.size()
        ui.section(page, lang.tr("{0} members", str(count)))
        if admin:
            page.add(ui.row(FontImage.MATERIAL_CAMPAIGN, "Only admins can send", None,
                            ui.toggle("adminsOnly", row.adminsOnly(),
                                      lambda on: _edit(row, row.title(), row.about(), row.disappearingSeconds(),
                                                       on, None))))
            page.add(ui.tap(ui.row(FontImage.MATERIAL_LINK, "Invite with a link", "Anyone with the link can join",
                                   None), "invite", lambda e: _invite(conversationId)))
            page.add(ui.tap(ui.row(FontImage.MATERIAL_PERSON_ADD, "Add people", None, None), "addMember",
                            lambda e: _addMember(conversationId, form)))
        if members is not None:
            for member in members:
                if member.role() == "OWNER":
                    word = "Owner"
                elif member.role() == "ADMIN":
                    word = "Admin"
                else:
                    word = "Member"
                role = ui.badge(word, "PlBadge")
                line = ui.person(member.displayName(), member.username(), role)
                if admin and member.username() != messenger.me() and member.role() != "OWNER":
                    page.add(ui.tap(line, "member-" + member.username(),
                                    lambda e, m=member: _memberOptions(conversationId, m, form)))
                else:
                    page.add(line)
    ui.section(page, "Privacy")
    if not store.bridged(conversationId):
        page.add(ui.tap(ui.row(FontImage.MATERIAL_VERIFIED_USER, "Safety numbers",
                               "Check that nobody is in the middle", None), "safety",
                        lambda e: _safety(conversationId, form)))
    if admin and not direct and row.bridge() != "BOT":
        page.add(ui.tap(ui.row(FontImage.MATERIAL_LINK,
                               "Linked to " + row.bridge() if store.bridged(conversationId) else "Link to Telegram",
                               "A bridged chat is not end-to-end encrypted", None), "bridge",
                        lambda e: _bridge(row, form)))
    ui.section(page, "")
    if direct and peer is not None:
        def blocked(done):
            telemetry.blocked(True)
            ui.say("Blocked")

        page.add(ui.tap(ui.row(FontImage.MATERIAL_BLOCK, "Block", None, None), "block",
                        lambda e: api.contacts().block(peer, Net.to(blocked, ui.fail))))
    page.add(ui.tap(ui.row(FontImage.MATERIAL_REPORT, "Report", None, None), "report",
                    lambda e: _report(conversationId, peer, form)))

    def clear(e):
        store.wipe(conversationId)
        ui.say("Cleared")

    page.add(ui.tap(ui.row(FontImage.MATERIAL_DELETE_SWEEP, "Clear history", "On this device only", None),
                    "clear", clear))
    if not direct:
        def left(done):
            store.wipe(conversationId)
            messenger.refreshConversations()
            nav.home()

        page.add(ui.tap(ui.row(FontImage.MATERIAL_LOGOUT, "Leave group", None, None), "leave",
                        lambda e: api.conversations().leave(conversationId, Net.to(left, ui.fail))))
    form.add(BorderLayout.CENTER, page)
    form.show()


def _edit(row, title, about, seconds, adminsOnly, done):
    def saved(fresh):
        store.conversation(fresh, True)
        if done is not None:
            done()

    api.conversations().edit(row.id(), ConversationEditDto(title, about, seconds, adminsOnly),
                             Net.to(saved, ui.fail))


def _invite(conversationId):
    def made(invite):
        link = "parley://join/" + invite.code()
        Display.getInstance().copyToClipboard(link)
        telemetry.inviteShared()
        Display.getInstance().share(lang.tr("Join {0} on Parley: {1}", invite.title(), link))

    api.conversations().invite(conversationId, Net.to(made, ui.fail))


def _addMember(conversationId, previous):
    form = ui.form("Add people", "AddMember")
    ui.back(form, previous)
    page = ui.page()
    who = ui.field(page, "Username", "username", "Their Parley username")

    def saved(fresh):
        store.conversation(fresh, True)
        previous.showBack()

    def add(e):
        api.conversations().addMember(conversationId, MemberChangeDto(who.getText().strip(), "MEMBER"),
                                      Net.to(saved, ui.fail))

    page.add(ui.primary("Add", "add", add))
    form.add(BorderLayout.CENTER, page)
    form.show()


def _memberOptions(conversationId, member, previous):
    form = ui.form(member.displayName(), "Member")
    ui.back(form, previous)
    page = ui.page()
    isAdmin = member.role() == "ADMIN"

    def saved(fresh):
        store.conversation(fresh, True)
        previous.showBack()

    def toggle(e):
        api.conversations().setRole(conversationId, member.username(),
                                    MemberChangeDto(member.username(), "MEMBER" if isAdmin else "ADMIN"),
                                    Net.to(saved, ui.fail))

    page.add(ui.secondary("Remove admin" if isAdmin else "Make admin", "toggleAdmin", toggle))
    page.add(ui.danger("Remove from group", "removeMember",
                       lambda e: api.conversations().removeMember(conversationId, member.username(),
                                                                  Net.to(saved, ui.fail))))
    form.add(BorderLayout.CENTER, page)
    form.show()


def _safety(conversationId, previous):
    form = ui.form("Safety numbers", "Safety")
    ui.back(form, previous)
    page = ui.page()
    page.setName("safetyNumbers")
    page.add(ui.text("Compare these with the other person's screen. If they match, "
                     "nobody can read your messages but the two of you.", "PlMuted"))
    form.add(BorderLayout.CENTER, page)
    telemetry.safetyNumberViewed()

    def got(devices):
        me = messenger.me()
        shown = 0
        for device in devices:
            if device.username() == me:
                continue
            theirs = sessions.identityOf(device.username(), device.deviceId())
            if theirs is None:
                continue
            shown += 1
            ui.section(page, device.username())
            number = SpanLabel(safetynumber.of(me, identity.publicKey(), device.username(), theirs), "PlSafety")
            number.setTextUIID("PlSafety")
            number.setName("safety-" + device.username() + "-" + str(device.deviceId()))
            page.add(number)
        if shown == 0:
            page.add(ui.text("Send a message first: the numbers come from the keys the "
                             "chat was set up with.", "PlMuted"))
        form.revalidate()

    api.conversations().devices(conversationId, Net.to(got, ui.fail))
    form.show()


def _report(conversationId, peer, previous):
    def given(why):
        evidence = ""
        recent = store.messages(conversationId)
        for each in recent[max(0, len(recent) - 5):]:
            evidence += each.sender + ": " + store.preview(each) + "\n"

        def done(sent):
            telemetry.reported()
            ui.say("Reported. Thank you.")
            previous.showBack()

        api.contacts().report(ReportDto(peer, conversationId, why, evidence), Net.to(done, ui.fail))

    ui.reason(previous, "Report", "The admins see the reason, and the last few messages "
              "of this chat as your device shows them. Nothing else of it ever leaves "
              "your device.", "Report", given)


def _bridge(row, previous):
    form = ui.form("Bridge", "Bridge")
    ui.back(form, previous)
    page = ui.page()
    page.add(ui.callout(FontImage.MATERIAL_WARNING, "Not end-to-end encrypted",
                        "Once linked, messages in this chat go through the server as plain text so "
                        "it can pass them to the other network. Earlier messages stay encrypted."))
    form.add(BorderLayout.CENTER, page)

    def got(status):
        if not status.telegram():
            page.add(ui.text("Bridges are not set up on this server.", "PlMuted"))
            form.revalidate()
            return
        page.add(ui.text(lang.tr("Add @{0} to the Telegram group, send it /id, and type "
                                 "the number it answers with here.", status.telegramBot()), "PlText"))
        chat = ui.field(page, "Telegram chat id", "chatId", "-100...")

        def linked(link):
            telemetry.bridgeLinked("telegram")
            messenger.refreshConversations()
            previous.showBack()

        def link(e):
            api.bridges().link(BridgeRequestDto(row.id(), "TELEGRAM", chat.getText().strip(), row.title()),
                               Net.to(linked, ui.fail))

        page.add(ui.danger("Link", "link", link))
        form.revalidate()

    api.bridges().status(Net.to(got, ui.fail))
    form.show()
