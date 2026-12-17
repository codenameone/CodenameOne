"""Where a post, a person or a tag in some text leads."""
from java.com.codename1.ui import CN

from plaza.feed import feedform, feedscreen, personform, postcache, postform
from plaza.ui import ui


def post(target):
    """A post given whole, or by its id (fetched first)."""
    if isinstance(target, str):
        _byId(target)
    elif not feedform.openBeside(target):
        postform.show(CN.getCurrentForm(), target)


def _byId(id):
    origin = CN.getCurrentForm()

    def found():
        got = postcache.post(id)
        if got is None:
            ui.say("That post is no longer there")
        else:
            postform.show(origin, got)

    postcache.fetch([id], ui.fail, found)


def person(username):
    personform.show(CN.getCurrentForm(), username)


def tag(name):
    feedscreen.show(CN.getCurrentForm(), "#" + name, "Tag", feedscreen.tag(name))


def fail():
    return ui.fail
