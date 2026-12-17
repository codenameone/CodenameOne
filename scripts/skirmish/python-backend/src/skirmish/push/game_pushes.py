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
"""``GamePushes``: the notifications the game sends. Each one brings a
player back for a reason they care about; none is sent for the sake of
sending."""
from java.com.codename1.backend.push import PushNotification, PushTarget
from java.java.util import ArrayList

from skirmish.push import push_devices
from skirmish.push import sender as senders


def _targets(pairs):
    out = ArrayList()
    for provider, token in pairs:
        out.add(PushTarget.of(provider, token))
    return out


def _send(s, username, message):
    pairs = push_devices.targets_of(s, username)
    if pairs:
        senders.sender().send(_targets(pairs), message.build(), None)


def challenge_accepted(s, host, challenger, code):
    """Someone opened the host's challenge link while the host was not
    waiting."""
    _send(s, host, PushNotification.builder().title("Challenge accepted")
          .body(challenger + " is waiting for you in the arena")
          .collapseKey("challenge-" + code).ttlSeconds(600).data("challenge", code))


def rewards_ready(s, username):
    """The daily rewarded-ad allowance is back."""
    _send(s, username, PushNotification.builder().title("Free chest ready")
          .body("Your daily rewards are back. Come and claim them")
          .collapseKey("rewards").data("screen", "shop"))


def flag_raised(s, admins, username, reason):
    """An admin learns about a new flag without watching the console."""
    for admin in admins:
        _send(s, admin, PushNotification.builder().title("Player flagged").body(username + ": " + reason)
              .collapseKey("flags").data("screen", "admin").data("player", username))


def friend_joined(s, inviter, friend):
    """Someone joined through the player's invite."""
    _send(s, inviter, PushNotification.builder().title("Your friend joined")
          .body(friend + " joined Skirmish through your invite")
          .collapseKey("friends").data("screen", "friends"))


def friend_played(s, inviter, friend, coins):
    """That friend finished a battle, and the inviter was paid for it."""
    _send(s, inviter, PushNotification.builder().title("Invite reward")
          .body(friend + " played their first battle. " + str(coins) + " coins are yours")
          .collapseKey("friends").data("screen", "friends"))


def broadcast(s, usernames, id, title, body, screen, campaign):
    """An operator's message to many players at once, through the same
    Codename One push service as everything else. ``screen`` and
    ``campaign`` ride in the data: the app opens that screen and reports
    the open to Codename One analytics under the campaign. Answers how many
    of the players had a device to send to."""
    targets = ArrayList()
    reached = 0
    for u in usernames:
        mine = push_devices.targets_of(s, u)
        if mine:
            reached += 1
            for provider, token in mine:
                targets.add(PushTarget.of(provider, token))
    if not targets.isEmpty():
        senders.sender().send(targets, PushNotification.builder().id(id).title(title).body(body)
                              .collapseKey("broadcast").ttlSeconds(24 * 60 * 60).data("screen", screen)
                              .data("campaign", campaign).data("broadcast", id).build(), None)
    return reached
