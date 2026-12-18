"""A feed on a screen of its own: a tag, a group, a person, the saved posts."""
from java.com.codename1.ui.layouts import BorderLayout

from plaza.feed.feedview import FeedView, Source
from plaza.net import api
from plaza.ui import ui


def show(previous, title, name, source):
    f = ui.form(title, name)
    ui.back(f, previous)
    view = FeedView("feed", source)
    f.add(BorderLayout.CENTER, view.view())
    f.show()
    view.reload()


def tag(name):
    return Source(lambda cursor, page, callback: api.feed().tag(name, cursor, callback))


def group(id):
    return Source(lambda cursor, page, callback: api.feed().group(id, cursor, callback))


def user(username):
    return Source(lambda cursor, page, callback: api.feed().user(username, cursor, callback))


def saved():
    return Source(lambda cursor, page, callback: api.feed().saved(cursor, callback))


def home():
    return Source(lambda cursor, page, callback: api.feed().home(cursor, callback))


def latest():
    return Source(lambda cursor, page, callback: api.feed().latest(cursor, callback))


def ranked():
    return Source(lambda cursor, page, callback: api.feed().ranked(page, callback), paged=True)
