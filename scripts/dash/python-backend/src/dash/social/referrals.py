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
"""``Referrals``: invite a friend, from the server's side.

The link is not made here. The app mints it with Codename One's
``Invites``, which carries the player's code in the link's payload, follows
it through the store to the friend's first launch, and reports the campaign
and the referrer to Codename One analytics with every event the friend
sends after. What the server adds is the economy: whose code it was, so
that the friend gets a welcome gift on joining and the inviter is paid once
the friend has played a race -- not for an install that never plays.

The rules are what keep it from being farmed: only an account younger than
``CLAIM_DAYS`` can be claimed for, once, never by its own inviter or by
someone it invited, and an inviter is paid for at most ``MAX_REWARDED``
friends.
"""
from sqlalchemy import func, select

from dash import clock, ids
from dash.domain import Profile, Referral, ReferralCode
from dash.progress import progression
from dash.push import game_pushes
from dash.web import Status

JOINED = "joined"
PLAYED = "played"
FRIEND_COINS = 100
INVITER_COINS = 200
INVITER_XP = 20
MAX_REWARDED = 10
CLAIM_DAYS = 7
CODE_LENGTH = 10
PAGE = 100


def of(s, inviter, limit):
    """``ReferralRepository.of``: the invites of a player, newest first."""
    return list(s.scalars(select(Referral).where(Referral.inviter == inviter)
                          .order_by(Referral.joined_at.desc(), Referral.invitee.asc()).limit(limit)).all())


def newest(s, page, size):
    """``ReferralRepository.newest``: every invite, newest first."""
    return list(s.scalars(select(Referral).order_by(Referral.joined_at.desc(), Referral.invitee.asc())
                          .limit(size).offset(page * size)).all())


def count_by_inviter(s, inviter):
    return s.scalar(select(func.count()).select_from(Referral).where(Referral.inviter == inviter))


def count_rewarded(s, inviter):
    return s.scalar(select(func.count()).select_from(Referral)
                    .where(Referral.inviter == inviter, Referral.rewarded != 0))


def in_state(s, state):
    return s.scalar(select(func.count()).select_from(Referral).where(Referral.state == state))


def invite(s, username):
    """The player's code, made the first time they ask for it."""
    mine = list(s.scalars(select(ReferralCode).where(ReferralCode.username == username)).all())
    if not mine:
        code = ids.next_id()[:CODE_LENGTH]
        while s.get(ReferralCode, code) is not None:
            code = ids.next_id()[:CODE_LENGTH]
        s.add(ReferralCode(code=code, username=username, created_at=clock.wall()))
        s.flush()
    else:
        code = mine[0].code
    # InviteDto(code, joined, rewarded, maxRewarded, inviterCoins, friendCoins)
    return {"code": code, "joined": count_by_inviter(s, username), "rewarded": count_rewarded(s, username),
            "maxRewarded": MAX_REWARDED, "inviterCoins": INVITER_COINS, "friendCoins": FRIEND_COINS}


def _clip(value, limit):
    if value is None:
        return ""
    return value[:limit]


def claim(s, username, claim_body):
    """The friend's side: the app found an invite and the player is signed
    in."""
    code = "" if claim_body is None or claim_body.get("code") is None else str(claim_body.get("code")).strip()
    owner = s.get(ReferralCode, code) if code else None
    if owner is None:
        raise Status(404, "That invite is not known")
    inviter = owner.username
    if inviter == username:
        raise Status(400, "That is your own invite")
    if s.get(Referral, username) is not None:
        raise Status(409, "An invite was already counted for you")
    back = s.get(Referral, inviter)
    if back is not None and back.inviter == username:
        raise Status(400, "You invited that player")
    p = s.get(Profile, username)
    if p is None or p.created_at < clock.wall() - CLAIM_DAYS * clock.DAY:
        raise Status(400, "Invites count for new players only")
    s.add(Referral(invitee=username, inviter=inviter, code=code, campaign=_clip(claim_body.get("campaign"), 40),
                   channel=_clip(claim_body.get("channel"), 40), match_type=_clip(claim_body.get("match"), 20),
                   state=JOINED, rewarded=0, joined_at=clock.wall(), played_at=0))
    s.flush()
    sender = s.get(Profile, inviter)
    game_pushes.friend_joined(s, inviter, p.display_name)
    return progression.level_reward(s, username, "A gift from " + ("your friend" if sender is None
                                                                  else sender.display_name), FRIEND_COINS, 0)


def played(s, username):
    """Called after every race the player finishes. The first one makes an
    invited player count, and pays whoever invited them."""
    r = s.get(Referral, username)
    if r is None or r.state != JOINED:
        return
    r.state = PLAYED
    r.played_at = clock.wall()
    pay = count_rewarded(s, r.inviter) < MAX_REWARDED
    r.rewarded = 1 if pay else 0
    s.flush()
    if pay:
        friend = s.get(Profile, username)
        name = "Your friend" if friend is None else friend.display_name
        progression.level_reward(s, r.inviter, name + " played", INVITER_COINS, INVITER_XP)
        game_pushes.friend_played(s, r.inviter, name, INVITER_COINS)


def friends(s, username):
    out = []
    for r in of(s, username, PAGE):
        p = s.get(Profile, r.invitee)
        if p is not None:
            # FriendDto(displayName, trophies, state, rewarded, joinedAt)
            out.append({"displayName": p.display_name, "trophies": p.trophies, "state": r.state,
                        "rewarded": r.rewarded != 0, "joinedAt": r.joined_at})
    return out


def invitees(s, username):
    """The usernames ``username`` invited, for the friends leaderboard."""
    return [r.invitee for r in of(s, username, PAGE)]
