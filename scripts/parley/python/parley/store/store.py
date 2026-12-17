"""What this device holds of the conversations: who is in them, the last
thing said, how much is unread, and the history, which lives in the vault
(sealed under this device's key) and is read in when a chat is opened."""
import time

from parley.crypto import codec, vault
from parley.store import message as msg

# How many messages of one conversation are kept.
KEPT = 500
_INDEX = "index"

_conversations = {}
_summaries = {}
_history = {}
_listeners = []


class _State:
    loaded = False


_s = _State()


def _now():
    return int(time.time() * 1000)


def load():
    """Reads the conversation index out of the vault."""
    clear()
    index = vault.get(_INDEX)
    if index is None:
        return
    for name, value in index.items():
        if isinstance(value, dict):
            _summaries[name] = value


def clear():
    _s.loaded = False
    _conversations.clear()
    _summaries.clear()
    _history.clear()


def listen(listener):
    """Tells ``listener(conversationId)`` when something changed; the id is
    empty when the list as a whole did."""
    if listener not in _listeners:
        _listeners.append(listener)


def unlisten(listener):
    if listener in _listeners:
        _listeners.remove(listener)


def changed(conversationId):
    for each in list(_listeners):
        each(conversationId)


def setConversations(fresh):
    """The server's list of conversations: what it knows replaces what was
    held, but the messages stay."""
    _s.loaded = True
    _conversations.clear()
    for each in fresh:
        conversation(each, False)
    _saveIndex()
    changed("")


def conversation(row, announce=True):
    """Takes one conversation as the server describes it, or, with only an
    id, answers the conversation held under it."""
    if isinstance(row, str):
        return _conversations.get(row)
    _conversations[row.id()] = row
    summary = _summary(row.id())
    summary["title"] = row.title()
    summary["kind"] = row.kind()
    summary["bridge"] = "" if row.bridge() is None else row.bridge()
    summary["pinned"] = "1" if row.pinned() else ""
    summary["archived"] = "1" if row.archived() else ""
    summary["muted"] = "1" if row.muted() else ""
    if codec.num(summary.get("lastAt")) < row.lastActivityAt() and len(codec.string(summary.get("last"))) == 0:
        summary["lastAt"] = row.lastActivityAt()
    if announce:
        _saveIndex()
        changed(row.id())
    return None


def ids(archived):
    """The conversations to list, pinned first, then newest first."""
    out = [each for each in _summaries
           if flag(each, "archived") == archived and (not _s.loaded or each in _conversations)]
    out.sort(key=lambda each: (not flag(each, "pinned"), -lastAt(each), each))
    return out


def title(conversationId):
    return codec.string(_summary(conversationId).get("title"))


def kind(conversationId):
    return codec.string(_summary(conversationId).get("kind"))


def lastText(conversationId):
    return codec.string(_summary(conversationId).get("last"))


def lastAt(conversationId):
    return codec.num(_summary(conversationId).get("lastAt"))


def unread(conversationId):
    return codec.num(_summary(conversationId).get("unread"))


def unreadTotal():
    total = 0
    for each in _summaries:
        if not flag(each, "archived"):
            total += unread(each)
    return total


def flag(conversationId, name):
    return _summary(conversationId).get(name) == "1"


def bridged(conversationId):
    return len(codec.string(_summary(conversationId).get("bridge"))) > 0


def markRead(conversationId):
    if unread(conversationId) != 0:
        _summary(conversationId)["unread"] = 0
        _saveIndex()
        changed("")


def peer(conversationId, me):
    """The other person of a direct conversation, "" when it is not one."""
    row = _conversations.get(conversationId)
    if row is None or row.members() is None:
        return ""
    for each in row.members():
        if each.username() != me:
            return each.username()
    return ""


def messages(conversationId):
    """The history of a conversation, oldest first, with what has expired gone."""
    out = _history.get(conversationId)
    if out is None:
        out = []
        document = vault.get(_name(conversationId))
        stored = None if document is None else document.get("messages")
        if isinstance(stored, list):
            for each in stored:
                if isinstance(each, dict):
                    out.append(msg.fromMap(each))
        _history[conversationId] = out
    _expire(conversationId, out)
    return out


def unsent(me):
    """The messages of ``me`` that were never accepted by the server, by conversation."""
    out = {}
    for each in list(_summaries):
        for message in messages(each):
            if message.status == msg.SENDING and message.sender == me:
                out.setdefault(each, []).append(message)
    return out


def find(conversationId, key):
    stored = messages(conversationId)
    for message in reversed(stored):
        if message.key() == key:
            return message
    return None


def add(conversationId, message, me):
    """Adds a message in its place by time; False when it was already there."""
    stored = messages(conversationId)
    if find(conversationId, message.key()) is not None:
        return False
    at = len(stored)
    while at > 0 and stored[at - 1].at > message.at:
        at -= 1
    stored.insert(at, message)
    while len(stored) > KEPT:
        del stored[0]
    summary = _summary(conversationId)
    if message.at >= codec.num(summary.get("lastAt")):
        summary["last"] = preview(message)
        summary["lastAt"] = message.at
    if not message.mine(me) and message.kind != msg.SYSTEM:
        summary["unread"] = unread(conversationId) + 1
    save(conversationId)
    return True


def save(conversationId):
    """Writes the history of a conversation back and tells the listeners."""
    stored = _history.get(conversationId)
    if stored is None:
        return
    out = []
    soonest = 0
    for each in stored:
        out.append(each.toMap())
        if each.expiresAt > 0 and (soonest == 0 or each.expiresAt < soonest):
            soonest = each.expiresAt
    # The index says when the next message here disappears, so that it
    # goes on time in a conversation nobody has opened since the app
    # started, whose history is not in memory.
    _summary(conversationId)["expires"] = soonest
    vault.put(_name(conversationId), {"messages": out})
    _saveIndex()
    changed(conversationId)


def wipe(conversationId):
    """Clears a conversation's history; the conversation stays."""
    _history.pop(conversationId, None)
    vault.remove(_name(conversationId))
    summary = _summary(conversationId)
    summary["last"] = ""
    summary["unread"] = 0
    _saveIndex()
    changed(conversationId)


def expireAll():
    """Removes what has expired, in every conversation that has something due."""
    now = _now()
    for each in list(_summaries):
        expires = codec.num(_summaries[each].get("expires"))
        if each in _history or (expires > 0 and expires <= now):
            # messages() reads the history in and expires it.
            messages(each)


def _expire(conversationId, stored):
    from parley.chat import messenger
    now = _now()
    gone = False
    # The unread messages are the newest incoming ones; those among them
    # that expire unread come off the badge with them.
    count = unread(conversationId)
    me = messenger.me()
    seen = 0
    lost = 0
    for i in range(len(stored) - 1, -1, -1):
        message = stored[i]
        counted = seen < count and not message.mine(me) and message.kind != msg.SYSTEM
        if counted:
            seen += 1
        if message.expiresAt > 0 and message.expiresAt <= now:
            del stored[i]
            gone = True
            if counted:
                lost += 1
    summary = _summary(conversationId)
    if gone:
        summary["unread"] = count - lost
        summary["last"] = "" if len(stored) == 0 else preview(stored[-1])
        save(conversationId)
    elif codec.num(summary.get("expires")) > 0 and codec.num(summary.get("expires")) <= now:
        # A stale mark, from a history written before it was kept.
        save(conversationId)


def preview(message):
    """The line a conversation's row shows for ``message``."""
    if message.deleted:
        return "This message was deleted"
    if message.kind == msg.IMAGE:
        return "Photo"
    if message.kind == msg.VIDEO:
        return "Video"
    if message.kind == msg.VOICE:
        return "Voice message"
    if message.kind == msg.FILE:
        return "File" if message.media is None else codec.string(message.media.get("name"))
    return message.text


def _summary(conversationId):
    out = _summaries.get(conversationId)
    if out is None:
        out = {}
        _summaries[conversationId] = out
    return out


def _saveIndex():
    vault.put(_INDEX, dict(_summaries))


def _name(conversationId):
    return "c-" + conversationId
