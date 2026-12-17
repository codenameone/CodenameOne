"""The end of a battle: who won, what it was worth, and what next -- a
rewarded ad for bonus coins, reporting the opponent, the replay."""
from java.com.codename1.appkit import Net
from java.com.codename1.appreview import AppReview
from java.com.codename1.ui import CN, Dialog, Label
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.skirmish.api import AdRewardDto, ReportDto
from java.com.codenameone.examples.skirmish.rules import Replay
from java.java.lang import System

from skirmish.engage import ads, friends, telemetry
from skirmish.net import api, session
from skirmish.ui import cardart, nav, replayform, rewards, signinform, ui


class Outcome:
    """Everything the screen shows, from either a practice or an online
    match."""

    def __init__(self, mode, result, myCrowns, theirCrowns, trophies, coins, matchId, replay, name0, name1, me):
        self.mode = mode
        self.result = result
        self.myCrowns = myCrowns
        self.theirCrowns = theirCrowns
        self.trophies = trophies
        self.coins = coins
        self.matchId = matchId
        self.replay = replay
        self.name0 = name0
        self.name1 = name1
        self.me = me


def show(o):
    f = ui.form("", "result")
    friends.battleFinished(o.result)
    f.setLayout(BoxLayout.yCenter())
    title = "VICTORY" if o.result > 0 else "DEFEAT" if o.result < 0 else "DRAW"
    # The player's hero cheers a win; a loss gets the opponent's skeleton.
    if o.result >= 0:
        hero = cardart.heroOf(None if session.user() is None else session.user().username())
    else:
        hero = "skeleton_warrior"
    f.add(ui.centered(Label(cardart.hero(hero, CN.convertToPixels(30 if o.result > 0 else 22)), "RewardHero")))
    f.add(ui.centered(ui.label(title, "Victory" if o.result > 0 else "Defeat" if o.result < 0 else "Draw")))
    f.add(ui.centered(ui.label("%d  -  %d" % (o.myCrowns, o.theirCrowns), "ResultCrowns")))
    if o.trophies != 0 or o.coins != 0:
        f.add(ui.centered(ui.label("%s%d trophies   +%d coins" % ("+" if o.trophies > 0 else "", o.trophies, o.coins),
                                   "ResultReward")))
    signedIn = session.user() is not None
    if signedIn:
        bonus = ui.wood("Watch an ad: +20 coins", "rewardedAd", None)

        def granted():
            def paid(wallet):
                ui.toast("+20 coins (%d more today)" % wallet.adRewardsLeft())
                session.refreshUser(lambda: None, lambda s, m: None)
            api.shop().adReward(AdRewardDto(str(System.currentTimeMillis())), Net.to(paid, ui.failed))

        def watch(e):
            bonus.setEnabled(False)
            ads.rewarded(granted, lambda: ui.toast("No ad available right now"))

        bonus.addActionListener(watch)
        f.add(bonus)
    if o.replay is not None or o.matchId is not None:
        def watchReplay(e):
            if o.replay is not None:
                replayform.show(Replay.decode(o.replay), o.name0, o.name1, o.me, None)
            else:
                replayform.load(o.matchId)
        f.add(ui.stone("Watch the replay", "watchReplay", watchReplay))
    if signedIn and o.matchId is not None and o.mode == "online":
        f.add(ui.stone("Report opponent", "reportPlayer", lambda e: _report(o.matchId)))

    def proceed(e):
        if not signedIn:
            signinform.show()
            return
        # Levels and achievements the battle earned are celebrated on the way
        # home.
        session.refreshUser(lambda: ui.later(lambda: rewards.afterBattle(nav.home)),
                            lambda s, m: ui.later(nav.home))

    f.add(ui.wood("Continue" if signedIn else "Back", "continue", proceed))
    f.show()
    # A win is when to ask for a rating, and an advert then would spoil it:
    # one or the other, never both.
    if signedIn and o.result > 0 and AppReview.getInstance().shouldPrompt():
        AppReview.getInstance().requestReview()
    elif signedIn:
        ads.betweenBattles(ui.adFree())


def _report(matchId):
    reasons = ["Offensive name", "Abusive emotes", "Cheating", "Left on purpose"]
    d = Dialog("Report", BoxLayout.y())
    d.setName("reportDialog")

    def send(reason):
        d.dispose()

        def sent(flag):
            telemetry.screen("reported")
            ui.toast("Thanks. A moderator will look at it.")
        api.game().report(ReportDto(matchId, reason), Net.to(sent, ui.failed))

    for reason in reasons:
        d.add(ui.stone(reason, "reason-" + reason, lambda e, r=reason: send(r)))
    d.add(ui.button("Cancel", "LinkButton", "cancelReport", lambda e: d.dispose()))
    d.show()
