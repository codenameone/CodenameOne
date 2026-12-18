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
"""``SocialEndpoint``: ``SocialApi``'s routes."""
from flask import Blueprint

from skirmish.social import promotion, referrals
from skirmish.web import body, caller, endpoint

bp = Blueprint("social", __name__)


@bp.route("/api/social/invite", methods=["GET"])
@endpoint()
def invite(s):
    return referrals.invite(s, caller())


@bp.route("/api/social/claim", methods=["POST"])
@endpoint()
def claim(s):
    return referrals.claim(s, caller(), body())


@bp.route("/api/social/friends", methods=["GET"])
@endpoint()
def friends(s):
    return referrals.friends(s, caller())


@bp.route("/api/social/spotlight", methods=["GET"])
@endpoint()
def spotlight(s):
    return promotion.spotlight(s)
