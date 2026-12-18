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

"""``CallEndpoint``: ``CallApi``'s routes."""
from flask import Blueprint

from parley.call import calls
from parley.web import Status, body, caller, endpoint

bp = Blueprint("calls", __name__)


@bp.route("/api/calls", methods=["POST"])
@endpoint()
def start(s):
    username = caller()
    ask = body()
    try:
        started = calls.start(s, username, ask, False)
    except Status:
        raise
    except Exception:
        # Another caller claimed the callee's line in the same moment; the
        # unique key on call_line refused this one's insert. To the caller
        # that is a busy line, not a server error -- but only if a line really
        # is taken now: any other failure is reported as what it is.
        s.rollback()
        conversation_id = None if ask is None else ask.get("conversationId")
        if ask is None or not calls.line_taken(s, username, conversation_id):
            raise
        return calls.start(s, username, ask, True)
    calls.ring(s, started)
    return started


@bp.route("/api/calls/<id_>/signal", methods=["POST"])
@endpoint()
def signal(s, id_):
    return calls.signal(s, caller(), id_, body())


@bp.route("/api/calls", methods=["GET"])
@endpoint()
def history(s):
    return calls.history(s, caller())


@bp.route("/api/calls/ice", methods=["GET"])
@endpoint()
def ice_servers(s):
    return calls.ice(s, caller())
