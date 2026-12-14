"""The answer to a REST call, turned into one of two calls: ``ok`` with the
value, or ``failed`` with a status and a message a person can read.

An answer that arrives after the session changed -- signed out, locked,
another account signed in -- is dropped: it belongs to a screen that is
gone, and could show one account's data on another's screen.
"""
from java.com.codename1.ui.plaf import UIManager
from java.com.codenameone.examples.bastion.api import Refusal

from bastion.net import session
from bastion.ui import lang

_last = {"code": None}


def to(ok, failed):
    epoch = session.epoch()

    def completed(response):
        if epoch != session.epoch():
            return
        if response is None:
            _last["code"] = None
            failed(0, lang.tr("Could not reach the server. Check your connection."))
            return
        status = response.getResponseCode()
        if 200 <= status < 300:
            ok(response.getResponseData())
            return
        failed(status, _reason(response, status))

    return completed


def _reason(response, status):
    _last["code"] = None
    body = response.getResponseData()
    if isinstance(body, str) and 0 < len(body) < 300 and "<" not in body and "{" not in body:
        _last["code"] = Refusal.code(body)
        return localize(body)
    if status == 401:
        return lang.tr("Please sign in again.")
    if status == 403:
        return lang.tr("Your account is not allowed to do that.")
    if status == 429:
        return lang.tr("Too many attempts. Wait a moment and try again.")
    return lang.tr("Something went wrong ({0}). Try again.", str(status))


def localize(body):
    """A refusal from the server in the chosen language: its code picks the
    sentence, its values fill it."""
    code = Refusal.code(body)
    if code is None:
        return body
    key = "error." + code
    pattern = UIManager.getInstance().localize(key, None)
    if pattern is None or len(pattern) == 0 or pattern == key:
        return Refusal.english(body)
    return Refusal.fill(pattern, Refusal.values(body))


def refusalCode():
    """The code of the last refusal, so a screen can act on one in
    particular (an unknown device, a passkey wanted)."""
    return _last["code"]
