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

"""``MessagePushes``: the notifications about messages and calls. A person
who turned a kind off, or has no device registered, hears nothing."""
from java.com.codename1.backend.push import PushNotification, PushTarget
from java.java.lang import Boolean, Integer
from java.java.util import ArrayList, HashMap

from parley.domain import Preference
from parley.push import push_devices
from parley.push import sender as senders


def _targets(pairs):
    to = ArrayList()
    for provider, token in pairs:
        to.add(PushTarget.of(provider, token))
    return to


def wake(s, username, group):
    """Tells a device there is something to fetch; the notification names
    nobody, because the server cannot read the message."""
    wants = s.get(Preference, username)
    if wants is not None and not (wants.notify_groups if group else wants.notify_messages):
        return
    pairs = push_devices.targets_of(s, username)
    if not pairs:
        return
    message = (PushNotification.builder().title("Parley").body("You have a new message")
               .collapseKey("parley-sync").data("type", "sync").build())
    senders.sender().send(_targets(pairs), message, None)


def _voip(info):
    apns = HashMap()
    apns.put("pushType", "voip")
    return PushNotification.builder().data("cn1call", info).platform("apns", apns).build()


def ring(s, username, call_id, uuid, caller_name, caller_handle, video):
    wants = s.get(Preference, username)
    if wants is not None and not wants.notify_calls:
        return
    call = HashMap()
    call.put("uuid", uuid)
    call.put("handle", caller_handle)
    call.put("handleType", "generic")
    call.put("displayName", caller_name)
    call.put("video", Boolean.valueOf(bool(video)))
    call.put("ttl", Integer.valueOf(45))
    call.put("data", call_id)
    voip = push_devices.voip_targets(s, username)
    if voip:
        senders.sender().send(_targets(voip), _voip(call), None)
    others = push_devices.targets_of(s, username)
    if others:
        message = (PushNotification.builder().title(caller_name)
                   .body("Incoming video call" if video else "Incoming call")
                   .collapseKey("parley-call-" + call_id).ttlSeconds(45).data("type", "call")
                   .data("callId", call_id).build())
        senders.sender().send(_targets(others), message, None)


def cancel_ring(s, username, uuid):
    voip = push_devices.voip_targets(s, username)
    if not voip:
        return
    call = HashMap()
    call.put("uuid", uuid)
    call.put("handle", "parley")
    call.put("cancel", Boolean.TRUE)
    senders.sender().send(_targets(voip), _voip(call), None)
