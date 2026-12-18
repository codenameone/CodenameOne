"""What happened to the reader: answers, likes, reposts, new followers."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout

from plaza.feed import links, unread
from plaza.feed.postview import ago
from plaza.net import api
from plaza.ui import lang, ui


class NotificationsForm:
    def __init__(self, previous):
        self._form = ui.form("Notifications", "Notifications")
        self._list = ui.list("notifications")
        ui.back(self._form, previous)
        self._form.add(BorderLayout.CENTER, self._list)
        ui.pull(self._list, self.load)

    def load(self):
        def found(notices):
            self._fill(notices)
            api.social().markRead(Net.to(lambda count: unread.set(0), lambda status, message: None))

        api.social().notifications(Net.to(found, ui.failed(self._list, self.load)))

    def _fill(self, notices):
        lst = self._list
        lst.removeAll()
        for notice in notices:
            who = notice.actorName() or ""
            text = notice.text() if notice.text() else _sentence(notice.kind(), who)
            when = Label(ago(notice.createdAt()), "PzMuted")
            when.setShouldLocalize(False)
            row = ui.row(_icon(notice.kind()), text if len(who) == 0 else who, "" if len(who) == 0 else text, when)
            lst.add(ui.tap(row, "notice-" + notice.id(), lambda e, notice=notice: _open(notice)))
        if notices.isEmpty():
            lst.add(ui.empty(FontImage.MATERIAL_NOTIFICATIONS_NONE, "Nothing new", None))
        lst.revalidate()


def _open(notice):
    if notice.postId():
        links.post(notice.postId())
    elif notice.actor():
        links.person(notice.actor())


def _sentence(kind, who):
    if "reply" == kind:
        return lang.tr("answered you")
    if "repost" == kind:
        return lang.tr("reposted your post")
    if "reaction" == kind:
        return lang.tr("reacted to your post")
    if "follow" == kind:
        return lang.tr("started following you")
    if "request" == kind:
        return lang.tr("wants to connect with you")
    if "mention" == kind:
        return lang.tr("mentioned you")
    return lang.tr("A moderator looked at your post")


def _icon(kind):
    if "reply" == kind:
        return FontImage.MATERIAL_CHAT_BUBBLE_OUTLINE
    if "repost" == kind:
        return FontImage.MATERIAL_REPEAT
    if "reaction" == kind:
        return FontImage.MATERIAL_FAVORITE
    if "follow" == kind or "request" == kind:
        return FontImage.MATERIAL_PERSON_ADD
    if "mention" == kind:
        return FontImage.MATERIAL_ALTERNATE_EMAIL
    return FontImage.MATERIAL_SHIELD


def show(previous):
    screen = NotificationsForm(previous)
    screen._form.show()
    screen.load()
