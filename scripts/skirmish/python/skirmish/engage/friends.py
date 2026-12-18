"""Inviting friends. A player shares a link carrying their invite code; the
friend who installs from it is credited, and so is the player, once the
server has checked the code. A link that arrives before anyone is signed in
waits in Preferences until someone is."""
from java.com.codename1.analytics.invite import InviteListener, InviteRequest, Invites
from java.com.codename1.appkit import Net
from java.com.codename1.io import Log, Preferences
from java.com.codenameone.examples.skirmish.api import InviteClaimDto

from skirmish.engage import telemetry
from skirmish.net import api, session

CAMPAIGN = "friends"
_PENDING = "skirmish.invite."


class _Listener(InviteListener):
    def inviteReceived(self, a):
        from skirmish.ui import ui
        if not a.getPayload():
            return
        Preferences.set(_PENDING + "code", a.getPayload())
        Preferences.set(_PENDING + "campaign", a.getCampaign() or "")
        Preferences.set(_PENDING + "channel", a.getChannel() or "")
        Preferences.set(_PENDING + "match", a.getMatchType() or "")
        if session.user() is not None:
            ui.later(claimPending)

    def attributionUnavailable(self, reason):
        pass


def start():
    Invites.setInviteListener(_Listener())
    Invites.checkForInvite()


def claimPending():
    code = Preferences.get(_PENDING + "code", "")
    if not code or session.user() is None:
        return
    claim = InviteClaimDto(code, Preferences.get(_PENDING + "campaign", ""),
                           Preferences.get(_PENDING + "channel", ""), Preferences.get(_PENDING + "match", ""))

    def ok(reward):
        from skirmish.ui import rewards, ui
        _clear()
        telemetry.inviteAccepted()
        ui.later(lambda: rewards.show(reward, lambda: None))

    def failed(status, message):
        # Refused for good (a used or unknown code): no point keeping it.
        if 400 <= status < 500:
            _clear()
        Log.p("Invite not credited: " + str(status) + " " + str(message))

    api.social().claim(claim, Net.to(ok, failed))


def _clear():
    for key in ("code", "campaign", "channel", "match"):
        Preferences.delete(_PENDING + key)


def share(mine):
    invite = Invites.create(InviteRequest.create()
                            .campaign(CAMPAIGN)
                            .channel("share_sheet")
                            .payload(mine.code())
                            .title("Join me in Skirmish")
                            .description("A real-time card battle. Build a deck and fight me.")
                            .build())
    Invites.share(invite, "Battle me in Skirmish! You get " + str(mine.friendCoins())
                  + " coins to start with: " + str(invite.getUrl()))
    telemetry.inviteSent(CAMPAIGN)


def campaignLink(campaign):
    """A link for a campaign the operator runs from the console."""
    return Invites.create(InviteRequest.create()
                          .campaign(campaign)
                          .channel("console")
                          .title("Skirmish")
                          .description("A real-time card battle")
                          .build())


def battleFinished(result):
    _once("first_battle")
    if result > 0:
        _once("first_win")


def _once(action):
    key = _PENDING + "conv." + action
    if not Preferences.get(key, False):
        Preferences.set(key, True)
        Invites.conversion(action)
