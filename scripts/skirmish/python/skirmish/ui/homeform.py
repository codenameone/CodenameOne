"""The menu between battles, built to pull the player into the next one: their
hero and level up top, the battle button where the thumb is, chests waiting to
be opened, today's quests with a claim button the moment one is done, and the
deck as a row of cards."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanButton
from java.com.codename1.io import Preferences
from java.com.codename1.ui import Button, CN, Component, Container, FontImage, Form, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.plaf import Style
from java.com.codenameone.examples.skirmish.api import ClaimDto

from skirmish.engage import ads, telemetry
from skirmish.net import api, session
from skirmish.ui import cardart, nav, rewards, ui

# The banner the operator sets from the console's Promote tab, as of the last
# time home was shown.
_state = {"spotlight": None}


def show():
    p = session.user()
    f = ui.form("", "home")
    f.setLayout(BorderLayout())
    f.getToolbar().hideToolbar()
    header = Container(BorderLayout())
    header.setUIID("HomeHeader")
    # The toolbar is hidden here, so nothing else keeps the header out from
    # under the notch.
    header.setSafeArea(True)
    f.add(BorderLayout.NORTH, header)
    col = ui.column()
    scroll = Container(BoxLayout.y())
    scroll.setScrollableY(True)
    scroll.add(ui.centeredColumn(col))
    f.add(BorderLayout.CENTER, scroll)
    banner = ads.banner(ui.adFree())
    if banner is not None:
        f.add(BorderLayout.SOUTH, banner)
    _fill(f, header, col, p, rewards.progress())
    f.show()

    def found(s):
        _state["spotlight"] = s
        if session.user() is not None and CN.getCurrentForm() is f:
            _fill(f, header, col, session.user(), rewards.progress())
            f.revalidate()

    api.social().spotlight(Net.to(found, lambda s, m: None))

    def refreshed():
        if session.user() is None or CN.getCurrentForm() is not f:
            return
        now = rewards.progress()
        if now is not None:
            telemetry.describe(now.level(), session.user().trophies())
        _fill(f, header, col, session.user(), now)
        f.revalidate()
        _offerTutorial(now)

    rewards.refresh(refreshed)


def _offerTutorial(now):
    """A new player is walked through a training battle before anything
    else. Offered once per account on this device; "How to play" brings it
    back."""
    from skirmish.ui import tutorial
    if now is None or now.tutorialDone():
        return
    key = "tutorialOffered-" + session.user().username()
    if Preferences.get(key, False):
        return
    Preferences.set(key, True)
    tutorial.start()


def _fill(f, header, col, p, g):
    from skirmish.forge import forgehome
    from skirmish.ui import (achievementsform, battleform, deckform, friendsform, historyform, leaderboardform,
                             matchmakingform, settingsform, shopform, tutorial)
    header.removeAll()
    col.removeAll()
    header.add(BorderLayout.WEST, Label(cardart.face(cardart.heroOf(p.username()), CN.convertToPixels(11)),
                                        "Container"))
    who = Container(BoxLayout.y())
    nameRow = BoxLayout.encloseX(Label(p.displayName(), "PlayerNameBig"))
    if g is not None:
        lvl = Label("Lv %d" % g.level(), "LevelBadge")
        lvl.setName("level")
        nameRow.add(lvl)
        who.add(nameRow)
        xp = Container(BorderLayout())
        xp.add(BorderLayout.CENTER, ui.bar(g.xp() - g.levelStart(), g.levelEnd() - g.levelStart(), 0x7be07b))
        pad = BoxLayout.encloseY(xp)
        pad.getAllStyles().setPaddingUnit(Style.UNIT_TYPE_DIPS)
        pad.getAllStyles().setPadding(0.6, 0.6, 1.5, 1.5)
        who.add(pad)
        who.add(Label("%d / %d XP" % (g.xp() - g.levelStart(), g.levelEnd() - g.levelStart()), "XpText"))
    else:
        who.add(nameRow)
    header.add(BorderLayout.CENTER, who)
    wallet = Container(BoxLayout.y())
    wallet.add(_stat(FontImage.MATERIAL_EMOJI_EVENTS, p.trophies(), "Trophies"))
    wallet.add(_stat(FontImage.MATERIAL_MONETIZATION_ON, p.coins(), "Coins"))
    wallet.add(_stat(FontImage.MATERIAL_DIAMOND, p.gems(), "Gems"))
    header.add(BorderLayout.EAST, wallet)
    if p.suspended():
        col.add(ui.text("Your account is suspended. Online battles are closed to you until it is lifted.",
                        "Warning"))
    stage = Container(BorderLayout())
    stage.setUIID("HeroStage")
    hero = Label(cardart.hero(cardart.heroOf(p.username()), CN.convertToPixels(30)), "Container")
    hero.setName("hero")
    stage.add(BorderLayout.CENTER, FlowLayout.encloseCenter(hero))
    stage.add(BorderLayout.SOUTH, Label(arenaName(p.trophies()), "ArenaName"))
    col.add(stage)
    banner = _spotlightBanner()
    if banner is not None:
        col.add(banner)
    battle = ui.button("BATTLE", "BattleButton", "battleButton", lambda e: matchmakingform.queue())
    battle.setMaterialIcon(FontImage.MATERIAL_SPORTS_ESPORTS)
    col.add(battle)
    col.add(ui.row(ui.stone("Practice", "practiceButton", lambda e: battleform.practice()),
                   ui.stone("Challenge", "challengeButton", lambda e: matchmakingform.host())))
    if g is not None:
        col.add(ui.label("Chests", "SectionTitle"))
        col.add(_chests(g))
        col.add(ui.label("Daily quests", "SectionTitle"))
        for q in g.quests():
            col.add(_quest(q))
    col.add(ui.label("Your deck", "SectionTitle"))
    col.add(_deck(p.deck()))
    col.add(ui.wood("Forge", "forgeButton", lambda e: forgehome.show()))
    grid = Container(GridLayout(2, 4))
    grid.add(_tile("Friends", FontImage.MATERIAL_GROUP_ADD, "friendsButton", lambda e: friendsform.show()))
    grid.add(_tile("Deck", FontImage.MATERIAL_STYLE, "deckButton", lambda e: deckform.show()))
    grid.add(_tile("Shop", FontImage.MATERIAL_STOREFRONT, "shopButton", lambda e: shopform.show()))
    grid.add(_tile("Trophies", FontImage.MATERIAL_MILITARY_TECH, "achievementsButton",
                   lambda e: achievementsform.show()))
    grid.add(_tile("Replays", FontImage.MATERIAL_REPLAY, "replaysButton", lambda e: historyform.show()))
    grid.add(_tile("Leaders", FontImage.MATERIAL_LEADERBOARD, "leadersButton", lambda e: leaderboardform.show()))
    grid.add(_tile("How to play", FontImage.MATERIAL_SCHOOL, "tutorialButton", lambda e: tutorial.start()))
    grid.add(_tile("Settings", FontImage.MATERIAL_SETTINGS, "settingsButton", lambda e: settingsform.show()))
    col.add(grid)
    if p.admin():
        col.add(ui.button("Admin console", "AdminButton", "adminButton", lambda e: nav.adminConsole()))


def _opened(r):
    ui.later(lambda: rewards.show(r, show))


def _refused(s, m):
    ui.later(lambda: ui.failed(s, m))


def _chests(g):
    """The four chest slots. A full one opens on a tap; an empty one says how
    to fill it."""
    c = Container(GridLayout(1, 4))
    c.setName("chests")
    size = CN.convertToPixels(9)
    for i in range(4):
        if i < g.chests():
            b = Button("Open", cardart.chest(size, False), "ChestSlot")
            b.setName("chest%d" % i)
            b.setTextPosition(Component.BOTTOM)
            b.addActionListener(_openChest(b))
            c.add(b)
        else:
            l = Label("Empty", "ChestSlotEmpty")
            l.setTextPosition(Component.BOTTOM)
            l.setIcon(FontImage.createMaterial(FontImage.MATERIAL_LOCK, "ChestSlotEmpty", 5))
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
    barRow.add(BorderLayout.EAST, Label(" %d/%d" % (q.progress(), q.goal()), "XpText"))
    text.add(barRow)
    text.add(Label("+%d coins  +%d XP" % (q.coins(), q.xp()), "QuestReward"))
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


def _deck(cards):
    c = Container(GridLayout(1, 8))
    c.setUIID("DeckStrip")
    c.setName("deckStrip")
    if cards is not None:
        w = min(CN.convertToPixels(10),
                (min(CN.convertToPixels(ui.MAX_COLUMN_MM), CN.getDisplayWidth()) - CN.convertToPixels(12)) // 8)
        for cardId in cards:
            c.add(Label(cardart.card(cardId, w, False), "CardTile"))
    return c


def _spotlightBanner():
    """The spotlight: one line of news from the operator, and a tap that goes
    where it is about -- a Forge pack, or a screen of the game."""
    from skirmish.forge import packscreen
    s = _state["spotlight"]
    if s is None or not s.text():
        return None
    # A SpanButton, so a long line wraps instead of being cut off.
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


def _tile(text, icon, name, go):
    b = ui.button(text, "NavTile", name, go)
    b.setMaterialIcon(icon, 4.5)
    b.setTextPosition(Component.BOTTOM)
    return b


def _stat(icon, value, uiid):
    l = Label(str(value), uiid)
    l.setName(uiid)
    l.setMaterialIcon(icon)
    return l


def arenaName(trophies):
    """The arena a trophy count has reached. Cosmetic only: matchmaking pairs
    by trophies, not by arena."""
    if trophies < 300:
        return "Training Grounds"
    if trophies < 800:
        return "Goblin Gorge"
    if trophies < 1500:
        return "Frost Peak"
    return "Royal Arena"
