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

"""``BridgeEndpoint`` and ``WebhookController``: ``BridgeApi``'s routes, and
the webhooks the two networks call (which prove themselves by a secret in the
path or a signature, not by signing in)."""
import json

from flask import Blueprint, request

from parley import web
from parley.bridge import bridges, telegram_bridge, whatsapp_cloud_bridge
from parley.web import Status, body, caller, endpoint, text_response

bp = Blueprint("bridges", __name__)


@bp.route("/api/bridges/status", methods=["GET"])
@endpoint()
def status(s):
    return bridges.status()


@bp.route("/api/bridges", methods=["GET"])
@endpoint()
def list_(s):
    return bridges.list_(s, caller())


@bp.route("/api/bridges", methods=["POST"])
@endpoint()
def link(s):
    username = caller()
    ask = body()
    try:
        return bridges.link(s, username, ask)
    except Status:
        raise
    except Exception:
        s.rollback()
        raise Status(409, "That chat or conversation was just linked")


@bp.route("/api/bridges/<id_>", methods=["DELETE"])
@endpoint()
def unlink(s, id_):
    return bridges.unlink(s, caller(), id_)


def _update(raw):
    try:
        parsed = json.loads(raw.decode("utf-8"))
    except ValueError:
        raise Status(400, "That is not JSON")
    if not isinstance(parsed, dict):
        raise Status(400, "That is not a JSON object")
    return parsed


@bp.route("/bridge/telegram/<secret>", methods=["POST"])
@endpoint(auth=None)
def telegram(s, secret):
    if not telegram_bridge.authentic(secret, request.headers.get("X-Telegram-Bot-Api-Secret-Token")):
        return text_response(404, "Not found")
    message = telegram_bridge.message(_update(request.get_data()))
    if message is not None:
        bridges.incoming(s, bridges.TELEGRAM, message[0], message[1], message[2], message[3])
    return text_response(200, "ok")


@bp.route("/bridge/whatsapp", methods=["GET"])
@endpoint(auth=None)
def verify(s):
    challenge = request.args.get("hub.challenge")
    if not whatsapp_cloud_bridge.verifies(request.args.get("hub.mode"), request.args.get("hub.verify_token")) \
            or challenge is None:
        return text_response(404, "Not found")
    return text_response(200, challenge)


@bp.route("/bridge/whatsapp", methods=["POST"])
@endpoint(auth=None)
def whatsapp(s):
    raw = request.get_data()
    if not whatsapp_cloud_bridge.signed(raw, request.headers.get("X-Hub-Signature-256")):
        return text_response(404, "Not found")
    for message in whatsapp_cloud_bridge.messages(_update(raw)):
        bridges.incoming(s, bridges.WHATSAPP, message[0], message[1], message[2], message[3])
    return text_response(200, "ok")
