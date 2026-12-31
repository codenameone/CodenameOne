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
"""``com.codename1.appkit.server.Text``: checking the text a request
carries, with the reasons the app shows when it is wrong."""
from fieldline.web import Status


def _text(value, what):
    if value is None:
        return ""
    if not isinstance(value, str):
        raise Status(400, "That is not a value for " + what)
    return value.strip()


def optional(value, limit, what):
    text = _text(value, what)
    if len(text) > limit:
        raise Status(400, "That is too long for " + what)
    return text


def required(value, limit, what):
    text = optional(value, limit, what)
    if len(text) == 0:
        raise Status(400, "Tell us " + what)
    return text


def one_of(value, allowed, fallback, what):
    text = _text(value, what)
    if len(text) == 0:
        return fallback
    if text in allowed:
        return text
    raise Status(400, "That is not a value for " + what)
