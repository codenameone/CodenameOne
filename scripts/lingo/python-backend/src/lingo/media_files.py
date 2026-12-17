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
"""``MediaFiles``: recordings and seed videos at ``/media/<id>``, open to
anyone with the address, with ``ETag`` and single ``Range`` requests (a
video element seeks with them)."""
from flask import Blueprint, Response, request

from lingo.domain import Upload
from lingo.web import Status, endpoint

bp = Blueprint("media", __name__)


@bp.route("/media/<upload_id>", methods=["GET"])
@endpoint(auth=None)
def media(s, upload_id):
    upload = None if upload_id is None or len(upload_id) > 64 else s.get(Upload, upload_id)
    if upload is None:
        raise Status(404, "No such recording")
    tag = '"' + upload_id + '"'
    if request.headers.get("If-None-Match") == tag:
        return Response(b"", status=304, mimetype=upload.mime, headers={"ETag": tag})
    data = bytes(upload.data)
    wanted = byte_range(request.headers.get("Range"), len(data))
    if wanted is None:
        response = Response(data, status=200, content_type=upload.mime)
    elif len(wanted) == 0:
        return Response(b"", status=416, content_type="text/plain",
                        headers={"Content-Range": "bytes */" + str(len(data))})
    else:
        start, end = wanted
        response = Response(data[start:end + 1], status=206, content_type=upload.mime)
        response.headers["Content-Range"] = "bytes %d-%d/%d" % (start, end, len(data))
    response.headers["ETag"] = tag
    response.headers["Accept-Ranges"] = "bytes"
    response.headers["Cache-Control"] = "public, max-age=31536000, immutable"
    response.headers["X-Content-Type-Options"] = "nosniff"
    return response


def byte_range(header, length):
    """``(from, to)`` of a single ``bytes=`` range, ``()`` when it cannot be
    satisfied, None when there is none (or it is not one we serve)."""
    if header is None or not header.startswith("bytes=") or "," in header:
        return None
    spec = header[6:].strip()
    dash = spec.find("-")
    if dash < 0:
        return None
    try:
        if dash == 0:
            start = max(0, length - int(spec[1:]))
            end = length - 1
        else:
            start = int(spec[:dash])
            end = length - 1 if dash == len(spec) - 1 else min(length - 1, int(spec[dash + 1:]))
    except ValueError:
        return None
    if start >= length or start > end:
        return ()
    return (start, end)
