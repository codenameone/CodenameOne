# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.

"""``DemoBot``: the development server's bot, which answers whoever writes
to it. It is not end-to-end encrypted: it is the server, so it reads."""
import sys
import threading
import time

from parley import config, db
from parley.chat import conversations, messages, relays

_registered = [False]


def register():
    if config.is_development() and not _registered[0]:
        _registered[0] = True
        relays.register(_posted)


def reset_for_tests():
    _registered[0] = False


def _posted(s, conversation_id, sender, sender_name, text):
    if conversations.BOT == sender or conversations.bridge(s, conversation_id) != "BOT":
        return
    answer = reply(sender_name, text)
    threading.Thread(target=_answer, args=(conversation_id, answer), daemon=True).start()


def _answer(conversation_id, answer):
    try:
        time.sleep(0.8)
        taken = db.begin_exclusive()
        s = db.session()
        try:
            messages.post(s, conversation_id, conversations.BOT, answer)
            s.commit()
        except Exception:
            s.rollback()
            raise
        finally:
            s.close()
            db.end_exclusive(taken)
    except Exception as failed:
        sys.stderr.write("[bot] could not reply: %s\n" % failed)


def reply(name, text):
    said = text.strip()
    low = said.lower()
    if low in ("hi", "hello", "hey"):
        return 'Hi %s! I am the Parley demo bot. Ask me for "help".' % _first(name)
    if low == "help":
        return ("Try a group: start one from the chats list and add a demo account,"
                " alice, bob, carol or dan. Or call one of them. Anything else you"
                " write to me, I repeat.")
    if low == "privacy":
        return ("This chat is not end-to-end encrypted: I am the server, so I can read it."
                " Your chats with people are, and the server cannot read those.")
    return "You said: " + (said[:200] + "..." if len(said) > 200 else said)


def _first(name):
    space = name.find(" ")
    return name[:space] if space > 0 else name
