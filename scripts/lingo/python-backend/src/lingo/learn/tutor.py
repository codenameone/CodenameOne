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
#
"""``Tutor``: the cloud conversation partner. The app sends the scenario
and the turns so far; the reply is the partner's next line and, when the
learner's last line had a mistake, the correction (the part after
``FIX:``). With no model configured, or when the call fails, it answers an
empty, not-live reply and the app uses its on-device rules."""
import sys

from lingo.ai import claude_client

MAX_TURNS = 24
MAX_TEXT = 600
FIX = "FIX:"
OPENING = "(The learner is ready. Open the conversation.)"
NAMES = [["es", "Spanish"], ["fr", "French"], ["de", "German"], ["it", "Italian"], ["pt", "Portuguese"],
         ["ja", "Japanese"], ["en", "English"], ["nl", "Dutch"]]


def language_name(tag):
    base = tag or ""
    dash = base.find("-")
    if dash > 0:
        base = base[:dash]
    for row in NAMES:
        if row[0] == base:
            return row[1]
    return tag or ""


def system(language_tag, level, scenario):
    # TutorPrompt.system, word for word.
    language = language_name(language_tag)
    return ("You are a friendly " + language + " conversation partner for a learner at CEFR "
            + "level " + (level or "A1") + ". "
            + "Role-play this scenario: " + (scenario or "small talk")
            + ". Reply only in " + language + ", in one or two short sentences the learner "
            + "can say back, and end with a question that keeps the conversation going. "
            + "If the learner's last message had a mistake, add a final line starting "
            + "with " + FIX + " giving the corrected sentence and a five-word reason in "
            + "English. Never discuss anything unrelated to practising the language.")


def split(text):
    whole = (text or "").strip()
    at = whole.rfind(FIX)
    if at < 0:
        return [whole, ""]
    return [whole[:at].strip(), whole[at + len(FIX):].strip()]


def _reply(text, correction, live):
    # TutorReplyDto(text, correction, available)
    return {"text": text, "correction": correction, "available": live}


def reply(request):
    claude = claude_client.client()
    if not claude.is_live() or not isinstance(request, dict):
        return _reply("", "", False)
    messages = []
    turns = request.get("turns") if isinstance(request.get("turns"), list) else []
    for turn in turns[max(0, len(turns) - MAX_TURNS):]:
        if not isinstance(turn, dict):
            continue
        t = turn.get("text") if isinstance(turn.get("text"), str) else ""
        messages.append({"role": "assistant" if turn.get("role") == "assistant" else "user",
                         "content": t[:MAX_TEXT]})
    if not messages:
        messages.append({"role": "user", "content": OPENING})
    body = {"max_tokens": 300, "system": system(request.get("language"), request.get("level"),
                                                request.get("scenario")), "messages": messages}
    try:
        parts = split(claude_client.text(claude.message(body)).strip())
        return _reply(parts[0], parts[1], True)
    except (IOError, OSError, ValueError) as failed:
        sys.stderr.write("Cloud tutor: " + str(failed) + "\n")
        return _reply("", "", False)
