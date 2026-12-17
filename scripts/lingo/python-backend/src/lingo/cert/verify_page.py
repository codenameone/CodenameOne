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
"""``VerifyPage``: ``/verify/<id>``, the page a certificate's QR code
opens -- whether the stored PDF still carries our signature."""
from flask import Blueprint, Response

from lingo.cert import certificates
from lingo.web import endpoint

bp = Blueprint("verify", __name__)


@bp.route("/verify/<certificate_id>", methods=["GET"])
@endpoint(auth=None)
def verify(s, certificate_id):
    result = certificates.verify(s, certificate_id)
    response = Response(page(result).encode("utf-8"), status=200 if result["found"] else 404,
                        content_type="text/html; charset=utf-8")
    response.headers["Content-Security-Policy"] = "default-src 'none'; style-src 'unsafe-inline'"
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["Cache-Control"] = "no-store"
    return response


def page(r):
    if not r["found"]:
        state = "Not found"
        detail = "No certificate has this number. Check the address you were given."
        color = "#c5292a"
    elif r["valid"]:
        state = "Genuine"
        detail = ("The signature is intact and was made by " + escape(r["signer"])
                  + ". Nothing in the certificate has changed since it was issued.")
        color = "#12805c"
    else:
        state = "Not valid"
        detail = "The certificate exists, but its signature does not check out."
        color = "#c5292a"
    out = ['<!doctype html><html lang="en"><head><meta charset="utf-8">',
           '<meta name="viewport" content="width=device-width,initial-scale=1">',
           "<title>Lingo certificate check</title><style>",
           "body{margin:0;font-family:-apple-system,Segoe UI,Roboto,sans-serif;",
           "background:#f4f5f8;color:#12161c}",
           "main{max-width:520px;margin:48px auto;padding:0 16px}",
           ".card{background:#fff;border-radius:20px;padding:28px;",
           "box-shadow:0 8px 30px rgba(16,24,40,.08)}",
           ".brand{color:#4f46e5;font-weight:800;letter-spacing:.3em;font-size:13px}",
           ".state{display:inline-block;margin:18px 0 6px;padding:6px 14px;",
           "border-radius:999px;color:#fff;font-weight:700;background:", color,
           "}h1{font-size:26px;margin:14px 0 4px}p{color:#667085;line-height:1.5}",
           "dl{display:grid;grid-template-columns:auto 1fr;gap:8px 16px;margin:20px 0 0}",
           "dt{color:#667085}dd{margin:0;font-weight:600}",
           "@media(prefers-color-scheme:dark){body{background:#12161c;color:#f2f4f7}",
           ".card{background:#1c222b}dd{color:#f2f4f7}}",
           '</style></head><body><main><div class="card">',
           '<div class="brand">LINGO</div>',
           '<div class="state">', state, "</div>"]
    if r["found"]:
        out += ["<h1>", escape(r["learnerName"]), "</h1>", "<p>completed <b>", escape(r["courseTitle"]),
                "</b></p>"]
    out += ["<p>", detail, "</p>"]
    if r["found"]:
        out += ["<dl><dt>Issued</dt><dd>", certificates.date(r["issuedAt"]), "</dd><dt>Number</dt><dd>",
                escape(r["id"]), "</dd><dt>Signature</dt><dd>", escape(r["algorithm"]),
                ", whole document" if r["wholeDocument"] else ", partial", "</dd></dl>"]
    out.append("</div></main></body></html>")
    return "".join(out)


def escape(text):
    if text is None:
        return ""
    out = []
    for ch in text:
        if ch == "<":
            out.append("&lt;")
        elif ch == ">":
            out.append("&gt;")
        elif ch == "&":
            out.append("&amp;")
        elif ch == '"':
            out.append("&quot;")
        elif ch == "'":
            out.append("&#39;")
        else:
            out.append(ch)
    return "".join(out)
