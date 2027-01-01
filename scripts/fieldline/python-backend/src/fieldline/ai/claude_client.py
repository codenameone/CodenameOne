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
"""``ClaudeClient``: the Messages API over plain HTTPS, and the choice of
provider (``Services.claude`` in the Java server).

``fieldline.ai.provider`` is ``anthropic`` or ``demo``. Unset, it is
``anthropic`` when ``fieldline.ai.key`` (``FIELDLINE_AI_KEY``) holds a key and
``demo`` otherwise; a demo client is not live, and the assistant and the
diagnostician then answer from their demo rules. ``fieldline.ai.model`` and
``fieldline.ai.url`` override the model and the endpoint.
"""
import json
import sys

from fieldline import config

VERSION = "2026-10-21"


class ClaudeClient:
    def __init__(self, url, key, model):
        base = url or ""
        while base.endswith("/"):
            base = base[:-1]
        self.url = base
        self.key = key
        self.model = model

    def is_live(self):
        return bool(self.key)

    def model_name(self):
        return self.model

    def message(self, request):
        """The parsed answer to one Messages request; IOError when there is
        no model or the API refused it."""
        if not self.is_live():
            raise IOError("No model is configured")
        import urllib.error
        import urllib.request
        request["model"] = self.model
        req = urllib.request.Request(self.url + "/v1/messages", data=json.dumps(request).encode("utf-8"),
                                     method="POST", headers={"x-api-key": self.key, "anthropic-version": VERSION,
                                                             "content-type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=60) as answer:
                body = answer.read()
        except urllib.error.HTTPError as e:
            text = e.read().decode("utf-8", "replace")
            why = text
            try:
                error = json.loads(text).get("error")
                if isinstance(error, dict) and error.get("message") is not None:
                    why = str(error.get("message"))
            except ValueError:
                pass
            raise IOError("Claude answered %d: %s" % (e.code, why))
        # The page of a proxy, or an answer that was cut off.
        try:
            parsed = json.loads(body.decode("utf-8"))
        except ValueError:
            parsed = None
        if not isinstance(parsed, dict):
            raise IOError("Claude answered with something that is no message")
        return parsed


def demo():
    return ClaudeClient(None, None, None)


def text(response):
    out = []
    content = response.get("content")
    if isinstance(content, list):
        for block in content:
            if isinstance(block, dict) and block.get("type") == "text" and block.get("text") is not None:
                out.append(block["text"])
    return "".join(out)


def stop_reason(response):
    reason = response.get("stop_reason")
    return "" if reason is None else str(reason)


def choose():
    chosen = config.get("fieldline.ai.provider", "").strip()
    key = config.get("fieldline.ai.key", "").strip()
    model = config.get("fieldline.ai.model", "claude-opus-5-5").strip()
    url = config.get("fieldline.ai.url", "https://api.anthropic.com").strip()
    kind = chosen.lower() if chosen else ("anthropic" if key else "demo")
    if kind == "anthropic":
        if not key:
            sys.stderr.write("Configuration error: fieldline.ai.provider is anthropic but there is no "
                             "fieldline.ai.key; answering from the demo rules\n")
            return demo()
        return ClaudeClient(url, key, model)
    if kind != "demo":
        sys.stderr.write("Configuration error: fieldline.ai.provider is '" + kind
                         + "', which is neither anthropic nor demo; answering from the demo rules\n")
    return demo()


_client = []


def client():
    if not _client:
        _client.append(choose())
    return _client[0]


def reset_for_tests():
    del _client[:]
