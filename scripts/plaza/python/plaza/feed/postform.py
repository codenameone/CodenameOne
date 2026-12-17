"""One post on a screen of its own, with the answers under it and a field to
write one. Also what the desktop shows beside the feed instead of a screen."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.plaza.api import NewCommentDto

from plaza.feed import network, postcache
from plaza.feed.postview import PostView, DETAIL, ago, width as postWidth
from plaza.net import api, session
from plaza.ui import burst, lang, ui, xp


def _links():
    from plaza.feed import links
    return links


class PostForm:
    def __init__(self, form, into, post, gone, w):
        self._post = post
        self._form = form
        self._host = form.getContentPane() if into is None else into
        self._answers = Container(BoxLayout.y())
        self._replying = ui.label("", "PzMuted")
        self._parent = ""
        self._fresh = None
        self._sendButton = None
        self._replyBar = None
        self._page = ui.page()
        self._page.add(PostView(post, DETAIL, w, _Gone(gone)))
        if network.comments():
            ui.section(self._page, "Answers")
            self._page.add(self._answers)
        self._host.add(BorderLayout.CENTER, self._page)
        self._field = TextField("", lang.tr("Write an answer"), 40, TextField.ANY)
        self._field.setUIID("PzField")
        self._field.getHintLabel().setUIID("PzFieldHint")
        self._field.setName("answer")
        if network.comments():
            write = Container(BorderLayout())
            write.setUIID("PzHomeBar")
            self._replying.setHidden(True)
            self._replying.setName("replying")
            self._replying.setShouldLocalize(False)
            write.add(BorderLayout.CENTER, self._field)
            self._sendButton = ui.flat(FontImage.MATERIAL_SEND, "send", lambda e: self._send())
            write.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(self._sendButton))
            me = session.user()
            if me is not None:
                face = ui.avatar(me.username() if me.displayName() is None else me.displayName())
                face.setSize(7.0)
                write.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(face))
            cancel = Button("", "PzBubbleLink")
            ui.icon(cancel, FontImage.MATERIAL_CLOSE, 3.0)
            cancel.setName("cancel-reply")

            def cancelled(e):
                self._parent = ""
                self._replying.setHidden(True)
                self._replyBar.setHidden(True)
                self._host.revalidate()

            cancel.addActionListener(cancelled)
            self._replyBar = BorderLayout.centerEastWest(self._replying, cancel, None)
            self._replyBar.setHidden(True)
            write.add(BorderLayout.NORTH, self._replyBar)
            self._host.add(BorderLayout.SOUTH, write)

    def load(self):
        postcache.fetch([self._post.id()], ui.fail, lambda: _refreshBars(self._host))
        if not network.comments():
            return
        api.feed().comments(self._post.id(), Net.to(self._fill, ui.fail))

    def _fill(self, found):
        self._answers.removeAll()
        net = network.get()
        me = session.user()
        staff = me is not None and (me.moderator() or me.admin())
        shown = 0
        for comment in found:
            if "live" != comment.state():
                continue
            shown += 1
            row = self._bubble(comment, net, me, staff)
            indent = comment.depth() if network.threaded() else 0
            if indent == 0:
                self._answers.add(row)
            else:
                wrap = Container(BorderLayout())
                wrap.setUIID("PzThread")
                wrap.getAllStyles().setMarginLeft(CN.convertToPixels(3.4 * (indent - 1)))
                wrap.add(BorderLayout.CENTER, row)
                self._answers.add(wrap)
        if shown == 0:
            self._answers.add(ui.empty(FontImage.MATERIAL_FORUM, "No answers yet", "Start the conversation."))
        self._host.revalidate()
        if self._fresh is not None:
            mine = _find(self._answers, "comment-" + self._fresh)
            self._fresh = None
            if mine is not None:
                self._page.scrollComponentToVisible(mine)
                mine.getAllStyles().setBgColor(0xfff3c4)
                mine.getAllStyles().setBgTransparency(255)

                def fade():
                    mine.getAllStyles().setBgTransparency(0)
                    mine.repaint()

                UITimer.timer(900, False, self._form, fade)

    def _bubble(self, comment, net, me, staff):
        row = Container(BorderLayout())
        row.setUIID("PzComment")
        row.setName("comment-" + comment.id())
        face = ui.avatar(comment.authorName())
        face.setSize(7.4)
        faceBox = Container(BorderLayout())
        faceBox.add(BorderLayout.NORTH, face)
        ui.tap(faceBox, "commenter-" + comment.id(), lambda e: _links().person(comment.author()))
        row.add(BorderLayout.WEST, faceBox)
        bubble = Container(BoxLayout.y())
        bubble.setUIID("PzBubble")
        who = Label(comment.authorName() or "", "PzBubbleName")
        who.setShouldLocalize(False)
        bubble.add(who)
        words = ui.text(comment.text(), "PzBubbleText")
        words.setShouldLocalize(False)
        bubble.add(words)
        body = Container(BoxLayout.y())
        body.add(bubble)
        actions = Container(FlowLayout())
        actions.setUIID("PzBubbleActions")
        when = Label(ago(comment.createdAt()), "PzBubbleMeta")
        when.setShouldLocalize(False)
        actions.add(when)
        if network.threaded() and comment.depth() < net.commentDepth():
            reply = Button(lang.tr("Reply"), "PzBubbleLink")
            reply.setName("reply-" + comment.id())
            reply.addActionListener(lambda e: self._reply(comment))
            actions.add(reply)
        if me is not None and (me.username() == comment.author() or staff):
            delete = Button(lang.tr("Delete"), "PzBubbleLink")
            delete.setName("delete-" + comment.id())
            delete.addActionListener(lambda e: api.post().removeComment(comment.id(),
                                                                         Net.to(lambda gone: self.load(), ui.fail)))
            actions.add(delete)
        body.add(actions)
        row.add(BorderLayout.CENTER, body)
        return row

    def _reply(self, to):
        self._parent = to.id()
        self._replying.setText(lang.tr("Replying to {0}", to.authorName()))
        self._replying.setHidden(False)
        self._replyBar.setHidden(False)
        self._field.startEditingAsync()
        self._host.revalidate()

    def _send(self):
        text = self._field.getText().strip()
        if len(text) == 0:
            return
        post = self._post
        burst.fromComponent(self._sendButton, FontImage.MATERIAL_SEND,
                            network.color(network.get().primaryColor(), network.primary()))
        CN.vibrate(12)
        xp.earn(xp.ANSWER_GIVEN)

        def made(c):
            self._fresh = c.id()
            postcache.commented(post.id())
            _refreshBars(self._page)
            self._field.setText("")
            self._parent = ""
            self._replying.setHidden(True)
            self._replyBar.setHidden(True)
            self.load()

        api.post().comment(post.id(), NewCommentDto(self._parent, text), Net.to(made, ui.fail))


class _Gone:
    """The host a post's view tells when the reader deletes it."""

    def __init__(self, gone):
        self._gone = gone

    def removed(self, id):
        self._gone()


def _refreshBars(component):
    if isinstance(component, PostView):
        component.bar()
    elif isinstance(component, Container):
        for i in range(component.getComponentCount()):
            _refreshBars(component.getComponentAt(i))


def _find(parent, name):
    for i in range(parent.getComponentCount()):
        c = parent.getComponentAt(i)
        if name == c.getName():
            return c
        if isinstance(c, Container):
            inner = _find(c, name)
            if inner is not None:
                return inner
    return None


def show(previous, post, write=False):
    """Opens a post; with ``write`` the answer field takes focus."""
    f = ui.form("Post", "Post")
    screen = PostForm(f, None, post, lambda: previous.showBack(), postWidth())
    ui.back(f, previous)
    f.show()
    screen.load()
    if write and network.comments():
        screen._field.startEditingAsync()


def embed(into, post, gone, w):
    """Shows a post inside ``into`` (the desktop's pane beside the feed)."""
    into.removeAll()
    screen = PostForm(into.getComponentForm(), into, post, gone, w)
    into.revalidate()
    screen.load()
