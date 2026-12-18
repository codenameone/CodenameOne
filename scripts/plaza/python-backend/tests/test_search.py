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
"""``SearchTest``: people search is a prefix scan of the indexed, folded display name."""
import api


def found(client, viewer, q):
    return api.text(api.get(client, "/api/people?q=" + q, viewer))


def test_a_prefix_finds_an_account_whatever_its_case_and_wildcards_find_nothing(client):
    viewer = api.member("search-viewer")
    who = api.member("Zelda-Findable")
    assert who in found(client, viewer, "zeld")
    assert who in found(client, viewer, "ZELDA-F")
    assert who in found(client, viewer, "zelda-findable@")
    assert who not in found(client, viewer, "findable")
    assert found(client, viewer, "%25").strip() == "[]"
    assert found(client, viewer, "_").strip() == "[]"
