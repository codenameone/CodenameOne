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

"""``Photos``: a picture an account or a conversation shows."""
from parley import b64, web
from parley.web import Status

MAX_BYTES = 512 * 1024


def image(photo):
    """The bytes of a photo, checked: a JPEG or a PNG whose type says so."""
    data = None if photo is None else web.string(photo, "data")
    if data is None:
        raise Status(400, "No photo")
    raw = b64.decode(data)
    if raw is None or len(raw) < 8:
        raise Status(400, "That is not a picture")
    if len(raw) > MAX_BYTES:
        raise Status(413, "That photo is too large")
    content_type = web.string(photo, "contentType")
    jpeg = raw[0] == 0xff and raw[1] == 0xd8
    png = raw[0] == 0x89 and raw[1:4] == b"PNG"
    if not ((jpeg and content_type == "image/jpeg") or (png and content_type == "image/png")):
        raise Status(415, "A photo is a JPEG or a PNG")
    return raw
