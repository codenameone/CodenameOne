"""Home: the runner on their stage in front of the city, the wallet and level
along the top, the side rails, the chests, PLAY and the bottom bar.

The screen is drawn at once from what is cached and drawn again when the
progress and the spotlight arrive, so it never waits on the network."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanButton
from java.com.codename1.io import Preferences
from java.com.codename1.ui import Button, CN, Component, Container, Dialog, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout, LayeredLayout
from java.com.codenameone.examples.dash.api import ClaimDto

from dash.engage import ads, telemetry
from dash.net import api, session
from dash.ui import kit, nav, portraits, rewards, ui

_state = {"spotlight": None}


def show():
    p = session.user()
    f = ui.form("", "home")
    f.setLayout(LayeredLayout())
    f.getToolbar().hideToolbar()
    f.setScrollable(False)
    f.add(kit.backdrop())
    front = Container(BorderLayout())
    front.setSafeArea(True)
    f.add(front)
    _fill(f, front, p, rewards.progress())
    f.show()

    def found(s):
        _state["spotlight"] = s
        if session.user() is not None and CN.getCurrentForm() is f:
            _fill(f, front, session.user(), rewards.progress())
            f.revalidate()

    api.social().spotlight(Net.to(found, lambda s, m: None))

    def refreshed():
        if session.user() is None or CN.getCurrentForm() is not f:
            return
        now = rewards.progress()
        if now is not None:
            telemetry.describe(now.level(), session.user().trophies())
        _fill(f, front, session.user(), now)
        f.revalidate()
        _offerTutorial(now)

    rewards.refresh(refreshed)


def _offerTutorial(now):
    """A player who never finished the tutorial is offered it once, on this
    device."""
    from dash.ui import runform
    if now is None or now.tutorialDone():
        return
    key = "tutorialOffered-" + session.user().username()
    if Preferences.get(key, False):
        return
    Preferences.set(key, True)
    runform.tutorial()


def _fill(f, front, p, g):
    from dash.ui import (achievementsform, crewsform, friendsform, historyform, leaderboardform, levelsform,
                         racelobby, runform, runnerform, settingsform, shopform)
    front.removeAll()
    runner = portraits.of(p.runner())

    top = Container(BorderLayout())
    top.setUIID("TopBar")
    into = 0 if g is None else g.xp() - g.levelStart()
    span = 1 if g is None else g.levelEnd() - g.levelStart()
    top.add(BorderLayout.WEST, kit.xpRing(portraits.face(runner, CN.convertToPixels(9)), into, span))
    nameRow = Container(BoxLayout.x())
    nameRow.add(Label(p.displayName(), "PlayerName"))
    if g is not None:
        lvl = Label("LV " + str(g.level()), "LevelBadge")
        lvl.setName("level")
        nameRow.add(lvl)
    wallet = Container(BoxLayout.x())
    wallet.add(kit.pill(FontImage.MATERIAL_MONETIZATION_ON, p.coins(), "Coins", "Coins", lambda e: shopform.show()))
    wallet.add(kit.pill(FontImage.MATERIAL_DIAMOND, p.gems(), "Gems", "Gems", lambda e: shopform.show()))
    top.add(BorderLayout.CENTER, BoxLayout.encloseY(nameRow, wallet))
    gear = ui.button("", "IconButton", "settingsButton", lambda e: settingsform.show())
    gear.setMaterialIcon(FontImage.MATERIAL_SETTINGS, 4.2)
    top.add(BorderLayout.EAST, FlowLayout.encloseMiddle(gear))
    front.add(BorderLayout.NORTH, top)

    mid = Container(BorderLayout())
    ready = 0
    if g is not None:
        for q in g.quests():
            if not q.claimed() and q.progress() >= q.goal():
                ready += 1
    mid.add(BorderLayout.WEST, kit.rail(
        kit.tile("Missions", FontImage.MATERIAL_TASK_ALT, "missionsButton", ready, lambda e: _missions(g)),
        kit.tile("Daily", FontImage.MATERIAL_TODAY, "dailyButton", 0, lambda e: runform.daily()),
        kit.tile("Trophies", FontImage.MATERIAL_MILITARY_TECH, "achievementsButton", 0,
                 lambda e: achievementsform.show()),
        kit.tile("Replays", FontImage.MATERIAL_REPLAY, "replaysButton", 0, lambda e: historyform.show())))
    mid.add(BorderLayout.EAST, kit.rail(
        kit.tile("Runner", FontImage.MATERIAL_CHECKROOM, "runnerButton", 0, lambda e: runnerform.show()),
        kit.tile("Friends", FontImage.MATERIAL_GROUP_ADD, "friendsButton", 0, lambda e: friendsform.show()),
        kit.tile("Crews", FontImage.MATERIAL_GROUPS, "crewsButton", 0, lambda e: crewsform.show()),
        kit.tile("Leaders", FontImage.MATERIAL_LEADERBOARD, "leadersButton", 0, lambda e: leaderboardform.show())))
    center = Container(BorderLayout())
    spot = _spotlightBanner()
    if p.suspended():
        center.add(BorderLayout.NORTH, ui.text("Your account is suspended. Races and leaderboards are "
                                               "closed to you until it is lifted.", "Warning"))
    hero = kit.stage(portraits.figure(runner, CN.convertToPixels(26)))
    hero.setName("hero")
    center.add(BorderLayout.CENTER, hero)
    league = Label(leagueName(p.trophies()), "LeagueName")
    league.setMaterialIcon(FontImage.MATERIAL_SHIELD, 3.4)
    trophies = Label(str(p.trophies()), "Trophies")
    trophies.setName("Trophies")
    trophies.setMaterialIcon(FontImage.MATERIAL_EMOJI_EVENTS, 3.4)
    center.add(BorderLayout.SOUTH, FlowLayout.encloseCenter(league, trophies))
    mid.add(BorderLayout.CENTER, center)
    front.add(BorderLayout.CENTER, mid)

    bottom = Container(BoxLayout.y())
    bottom.setUIID("HomeBottom")
    if spot is not None:
        bottom.add(spot)
    if g is not None:
        bottom.add(_chests(g))
    run = ui.button("PLAY", "GoButton", "runButton", lambda e: levelsform.show())
    run.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW, 6.0)
    bottom.add(run)
    quick = ui.button("Quick race", "RaceChip", "quickRaceButton", lambda e: racelobby.quick(None))
    quick.setMaterialIcon(FontImage.MATERIAL_BOLT, 3.6)
    party = ui.button("Party", "RaceChip", "partyButton", lambda e: racelobby.host(None))
    party.setMaterialIcon(FontImage.MATERIAL_HEADSET_MIC, 3.6)
    bottom.add(GridLayout.encloseIn(2, quick, party))
    bottom.add(kit.navBar("homeNav", p.admin()))
    banner = ads.banner(ui.adFree())
    if banner is not None:
        bottom.add(banner)
    front.add(BorderLayout.SOUTH, bottom)


def _missions(g):
    d = Dialog("Missions", BoxLayout.y())
    d.setName("missions")
    d.getContentPane().setScrollableY(True)
    if g is None or g.quests().isEmpty():
        d.add(Label("No missions right now.", "Muted"))
    else:
        for q in g.quests():
            d.add(_quest(q))
    d.add(ui.button("Close", "DialogAction", "closeMissions", lambda e: d.dispose()))
    d.showPacked(BorderLayout.CENTER, True)


def _opened(r):
    ui.later(lambda: rewards.show(r, show))


def _refused(s, m):
    ui.later(lambda: ui.failed(s, m))


def _chests(g):
    c = Container(GridLayout(1, 4))
    c.setName("chests")
    size = CN.convertToPixels(5.5)
    for i in range(4):
        if i < g.chests():
            b = Button("Open", portraits.crate(size, False), "CrateSlot")
            b.setName("chest" + str(i))
            b.setTextPosition(Component.BOTTOM)
            b.addActionListener(_openChest(b))
            c.add(b)
        else:
            l = Label("Win one", "CrateSlotEmpty")
            l.setTextPosition(Component.BOTTOM)
            l.setIcon(FontImage.createMaterial(FontImage.MATERIAL_ADD_CIRCLE_OUTLINE, "CrateSlotEmpty", 3.6))
            c.add(l)
    return c


def _openChest(b):
    def opened(e):
        b.setEnabled(False)
        api.progress().openChest(Net.to(_opened, _refused))
    return opened


def _quest(q):
    card = Container(BorderLayout())
    card.setUIID("QuestCard")
    card.setName("quest-" + q.id())
    text = Container(BoxLayout.y())
    text.add(Label(q.title(), "QuestTitle"))
    barRow = Container(BorderLayout())
    barRow.add(BorderLayout.CENTER, ui.bar(q.progress(), q.goal(), 0xffc94a))
    barRow.add(BorderLayout.EAST, Label(" " + str(q.progress()) + "/" + str(q.goal()), "XpText"))
    text.add(barRow)
    text.add(Label("+" + str(q.coins()) + " coins  +" + str(q.xp()) + " XP", "QuestReward"))
    card.add(BorderLayout.CENTER, text)
    if q.claimed():
        done = Label("Done", "Claimed")
        done.setMaterialIcon(FontImage.MATERIAL_CHECK_CIRCLE)
        card.add(BorderLayout.EAST, FlowLayout.encloseMiddle(done))
    elif q.progress() >= q.goal():
        claim = ui.button("Claim", "ClaimButton", "claim-" + q.id(), None)

        def claimed(e):
            claim.setEnabled(False)
            api.progress().claimQuest(ClaimDto(q.id()), Net.to(_opened, _refused))

        claim.addActionListener(claimed)
        card.add(BorderLayout.EAST, FlowLayout.encloseMiddle(claim))
    return card


def _spotlightBanner():
    from dash.forge import packscreen
    s = _state["spotlight"]
    if s is None or not s.text():
        return None
    b = SpanButton(s.text())
    b.setUIID("Spotlight")
    b.setTextUIID("SpotlightText")
    b.setIconUIID("SpotlightIcon")
    b.setName("spotlight")
    b.setMaterialIcon(FontImage.MATERIAL_CAMPAIGN, 4)

    def go(e):
        if s.packId():
            packscreen.show(s.packId())
        else:
            nav.screen(s.screen() or "")

    b.addActionListener(go)
    return b


def leagueName(trophies):
    if trophies < 300:
        return "Rookie Lane"
    if trophies < 800:
        return "Bronze Circuit"
    if trophies < 1500:
        return "Neon League"
    return "Skyline Masters"
