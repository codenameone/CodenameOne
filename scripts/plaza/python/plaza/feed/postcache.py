"""Posts, their counts and what the reader did to them, fetched together.

A feed is a list of ids; the posts are fetched once and shared by every screen,
which is why a like on the feed shows on the post screen without a request.
What the reader did (a reaction, a save) is applied the moment it is tapped and
confirmed or undone by the server's answer, and a refresh that was asked before
the tap never overwrites it."""
from java.com.codename1.appkit import Net
from java.com.codenameone.examples.plaza.api import CountsDto

from plaza.net import api

_posts = {}
_counts = {}
_mine = set()
_saved = set()
# The order each post was last toggled in, and the order refreshes were asked
# in: a refresh asked before the last toggle must not undo it.
_toggled = {}
_clock = 0
_in_flight = {}
# Posts found to be gone (deleted, hidden), so a stale id does not ask again.
_dead = set()


def clear():
    _posts.clear()
    _counts.clear()
    _mine.clear()
    _saved.clear()
    _dead.clear()


def post(id):
    return _posts.get(id)


def counts(id):
    return _counts.get(id)


def put(item):
    """Remembers a post (only a live one) or counts."""
    if item is None:
        return
    if isinstance(item, CountsDto):
        _counts[item.id()] = item
    elif "live" == item.state():
        _posts[item.id()] = item


def forget(id):
    _posts.pop(id, None)
    _counts.pop(id, None)
    _dead.add(id)


def reacted(id, kind):
    return (id + ":" + kind) in _mine


def reaction(id):
    """The kind of reaction the reader left on a post, or None."""
    prefix = id + ":"
    for entry in _mine:
        if entry.startswith(prefix):
            return entry[len(prefix):]
    return None


def saved(id):
    return id in _saved


def optimistic(id, kind, on):
    """Applies a tap before the server has answered."""
    global _clock
    _clock += 1
    _toggled[id] = _clock
    _in_flight[id] = _in_flight.get(id, 0) + 1
    if "save" == kind:
        if on:
            _saved.add(id)
        else:
            _saved.discard(id)
        return
    old = reaction(id)
    if old is not None:
        _mine.discard(id + ":" + old)
    if on:
        _mine.add(id + ":" + kind)


def answered(id):
    flying = _in_flight.get(id)
    if flying is None or flying <= 1:
        _in_flight.pop(id, None)
    else:
        _in_flight[id] = flying - 1


def commented(id):
    old = _counts.get(id)
    if old is not None:
        _counts[id] = CountsDto(id, old.reactions(), old.score(), old.comments() + 1, old.reposts())


def count(id, kind):
    """How many reactions of ``kind`` (None for all) a post has."""
    c = _counts.get(id)
    if c is None or c.reactions() is None:
        return 0
    total = 0
    for each in c.reactions():
        if kind is None or kind == each.name():
            total += each.count()
    return total


def fetch(ids, failed, done):
    """Fetches what is not cached for ``ids`` and answers ``done()`` when the
    posts, counts and the reader's own state have all arrived."""
    everything = sorted(set(ids))
    missing = [i for i in everything if i not in _posts and i not in _dead]
    if not everything:
        done()
        return
    pending = [1]
    failedOnce = [False]

    def finish():
        pending[0] -= 1
        if pending[0] == 0:
            done()

    def failing(status, message):
        if not failedOnce[0]:
            failedOnce[0] = True
            failed(status, message)
        finish()

    joined = ",".join(everything)
    if missing:
        pending[0] += 1

        def gotPosts(found):
            for p in found:
                if "live" == p.state():
                    _posts[p.id()] = p
                else:
                    _dead.add(p.id())
            finish()

        api.feed().posts(",".join(missing), Net.to(gotPosts, failing))

    pending[0] += 1

    def gotCounts(found):
        for each in found:
            _counts[each.id()] = each
        finish()

    api.feed().counts(joined, Net.to(gotCounts, failing))
    pending[0] += 1
    asked = _clock

    def gotMine(state):
        _remember(everything, state, asked)
        finish()

    api.feed().mine(joined, Net.to(gotMine, failing))
    finish()


def _remember(ids, state, asked):
    """Replaces what is known of the reader's reactions and saves, for the
    posts the reader has not touched since the request left."""
    settled = set()
    for id in ids:
        toggled = _toggled.get(id)
        if (toggled is not None and toggled > asked) or id in _in_flight:
            continue
        settled.add(id)
        old = reaction(id)
        if old is not None:
            _mine.discard(id + ":" + old)
        _saved.discard(id)
    if state is None:
        return
    if state.reactions() is not None:
        for entry in state.reactions():
            colon = entry.find(":")
            if colon > 0 and entry[:colon] in settled:
                _mine.add(entry)
    if state.saved() is not None:
        for id in state.saved():
            if id in settled:
                _saved.add(id)
