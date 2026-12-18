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
"""``LevelAi``: a level from a few words.

With ``ledge.ai.provider`` set (openai, anthropic, gemini, or url with
``ledge.ai.url``) a language model draws the level, and it is kept only if
the solver can finish it. Otherwise -- or when the model fails -- the level
is built from pieces chosen by the words (``LevelGenerator.solvable``), so
the feature works with no key at all.
"""
import json

from ledge import config, levels
from ledge.web import Status

MAX_PROMPT = 300
SOLVER_BUDGET = 20000000
SYSTEM = ("You design levels for a 2D platformer. Reply with a level "
          "sketch and nothing else. First line: a JSON object {\"name\": short title, "
          "\"theme\": one of meadow, cavern, foundry, sky, forge, \"par\": seconds, "
          "\"tuning\": {\"maxJumps\": 2}, \"abilities\": [\"move\", \"jump\", \"crouch\", "
          "\"dash\", \"walljump\", \"ladder\"]}. Then a line '---'. Then exactly 16 rows of "
          "equal length, 60 to 140 characters. Tiles: '.' air, '#' ground, '=' ledge you "
          "can jump up through, '/' and '\\\\' slopes, 'H' ladder, '^' spikes, '~' water. "
          "Things (each stands on the cell below it): S start (exactly one, left), X goal "
          "(exactly one, right), C checkpoint, o coin, * gem, h heart, k key, D door, s "
          "spring, e slime, w beetle, B brute, T turret, F frog, V bat. The bottom two rows "
          "are mostly ground. A jump rises 3 rows (5 with the double jump) and crosses 4 "
          "columns. Every gap must be crossable.")


def generate(prompt, seed):
    words = "" if prompt is None else prompt.strip()
    if len(words) > MAX_PROMPT:
        raise Status(400, "Describe the level in %d characters or fewer" % MAX_PROMPT)
    note = None
    if base() is not None:
        try:
            reply = ask(words)
        except Exception:
            reply = None
        sketch = sketch_of(reply)
        if sketch is not None and levels.check(sketch, SOLVER_BUDGET):
            return _generated(sketch, "ai", None)
        note = ("The level designer is unavailable, so here is one built from your words" if reply is None
                else "The drawn level could not be finished, so here is one built from the same words")
    sketch = levels.solvable(words, seed, SOLVER_BUDGET)
    if sketch is None:
        raise Status(503, "No finishable level came out of that; try other words")
    return _generated(sketch, "pieces", note)


def _generated(sketch, source, note):
    # GeneratedDto(sketch, source, note)
    return {"sketch": sketch, "source": source, "note": note}


def sketch_of(reply):
    """The level sketch inside a model's reply, without a closing fence."""
    if reply is None:
        return None
    start = reply.find("{")
    if start < 0 or reply.find("\n---\n", start) < 0:
        return None
    s = reply[start:]
    fence = s.find("```")
    return s[:fence] if fence >= 0 else s


def base():
    p = config.get("ledge.ai.provider", "").strip().lower()
    if p == "openai":
        return "https://api.openai.com/v1"
    if p == "anthropic":
        return "https://api.anthropic.com/v1"
    if p == "gemini":
        return "https://generativelanguage.googleapis.com/v1beta/openai"
    url = config.get("ledge.ai.url", "").strip()
    if p == "url" and url:
        return url
    return None


def _model():
    m = config.get("ledge.ai.model", "").strip()
    if m:
        return m
    p = config.get("ledge.ai.provider", "").strip().lower()
    if p == "anthropic":
        return "claude-haiku-5-5"
    if p == "gemini":
        return "gemini-3.5-flash-lite"
    return "gpt-6-luna"


def ask(words):
    """The model's reply through its OpenAI-compatible chat endpoint, or None."""
    import urllib.request
    b = base()
    model = _model()
    open_ai = b.lower().startswith("https://api.openai.com/") or model.lower().startswith("gpt-6")
    out = {"model": model, "messages": [{"role": "system", "content": SYSTEM},
                                        {"role": "user", "content": words if words else "Surprise me."}]}
    out["max_completion_tokens" if open_ai else "max_tokens"] = 4000
    req = urllib.request.Request(b + "/chat/completions", data=json.dumps(out).encode("utf-8"), method="POST",
                                 headers={"Authorization": "Bearer " + config.get("ledge.ai.key", ""),
                                          "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=150) as answer:
        if answer.status < 200 or answer.status >= 300:
            return None
        parsed = json.loads(answer.read().decode("utf-8"))
    choices = parsed.get("choices") if isinstance(parsed, dict) else None
    if not isinstance(choices, list) or not choices:
        return None
    msg = choices[0].get("message") if isinstance(choices[0], dict) else None
    content = msg.get("content") if isinstance(msg, dict) else None
    return content if isinstance(content, str) else None
