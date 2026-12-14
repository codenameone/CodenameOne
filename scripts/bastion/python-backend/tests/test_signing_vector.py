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
"""``SigningVectorTest``: the canonical text the server verifies, for the
vector the app's ``RequestSignerTest`` signs -- the same request must give
the same text on both sides, byte for byte."""
import hashlib

from java.com.codenameone.examples.bastion.api import SignedRequest


def test_canonical_form():
    body = '{"amount":1500,"memo":"rent"}'
    digest = hashlib.sha256(body.encode("utf-8")).digest()
    assert str(SignedRequest.canonical("POST", "/api/accounts/a1/withdraw", digest, "idem-0123456789abcdef",
                                       "AAECAwQFBgcICQoLDA0ODw", 1767225600000)) == (
        "POST|/api/accounts/a1/withdraw|27faf49a231437b9d9308db1799c1ab06d8665c087da17478d59acbefa20a125|"
        "idem-0123456789abcdef|AAECAwQFBgcICQoLDA0ODw|1767225600000")
    assert str(SignedRequest.field("v1;device=dev1;ts=1;nonce=n;sig=s", "device")) == "dev1"
