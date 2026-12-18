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
"""``Services.pushSender``: the sender every push goes through.

The senders are the Java server's own -- the app kit's ``CloudPushSender``
over the backend's ``CloudPush``, ``ConsolePushSender``,
``RecordingPushSender`` and ``MisconfiguredPushSender`` -- imported under
``java.``, and ``skirmish.push.provider`` picks one by the same rules:

- ``cloud``: the Codename One push service. It needs ``skirmish.push.app``,
  the app's push id, and ``skirmish.push.key``, a server key with the push
  scope; ``skirmish.push.url`` replaces the service's address.
- ``console``: prints each notification, on a development profile only.
- ``recording``: keeps each notification for the tests to read
  (``sender().all()``), on a development profile only.

Unset, it is ``recording`` on the ``test`` profile, ``console`` on the other
development profiles and ``cloud`` otherwise. A server whose push settings
are missing still starts and still serves deliveries: it logs a
configuration error at start-up and again for every notification it could
not send.
"""
from java.com.codename1.appkit.server.push import (CloudPushSender, ConsolePushSender, MisconfiguredPushSender,
                                                  RecordingPushSender)
from java.com.codename1.backend.push import CloudPush

from skirmish import config

_sender = []


def _missing(prefix, names_and_values):
    """The names, after ``prefix``, of the settings whose value is empty."""
    out = []
    for i in range(0, len(names_and_values) - 1, 2):
        if not names_and_values[i + 1].strip():
            out.append(prefix + names_and_values[i])
    return ", ".join(out)


def _choose():
    chosen = config.get("skirmish.push.provider", "").strip()
    kind = chosen if chosen else ("recording" if config.profile() == "test"
                                  else "console" if config.is_development() else "cloud")
    if kind.lower() in ("console", "recording"):
        if not config.is_development():
            return MisconfiguredPushSender("skirmish.push.provider=" + kind + " sends nothing and is refused on the '"
                                           + config.profile() + "' profile; set it to cloud")
        return ConsolePushSender() if kind.lower() == "console" else RecordingPushSender()
    if kind.lower() != "cloud":
        return MisconfiguredPushSender("skirmish.push.provider is '" + kind
                                       + "', which is none of cloud, console or recording")
    app = config.get("skirmish.push.app", "")
    key = config.get("skirmish.push.key", "")
    url = config.get("skirmish.push.url", "")
    missing = _missing("skirmish.push.", ["app", app, "key", key])
    if missing:
        return MisconfiguredPushSender("push provider 'cloud' is not configured; set " + missing)
    try:
        push = CloudPush(app.strip(), key.strip())
        return CloudPushSender(push.withEndpoint(url.strip()) if url.strip() else push)
    except Exception as err:
        return MisconfiguredPushSender("push provider 'cloud' is misconfigured: " + str(err))


def sender():
    """The ``PushSender`` the settings pick, made once."""
    if not _sender:
        _sender.append(_choose())
    return _sender[0]
