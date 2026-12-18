"""Rewards: the card that pops after a battle that earned something -- a level,
an achievement, a chest -- and the player's progress it is worked out from.
The server decides every reward; the card only shows the difference."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Component, Container, Dialog, FontImage, Label
from java.com.codename1.ui.animations import CommonTransitions
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.skirmish.api import RewardDto

from skirmish.engage import telemetry
from skirmish.net import api, session
from skirmish.ui import cardart, ui

_state = {"last": None}


def progress():
    """The progress fetched last, or None."""
    return _state["last"]


def refresh(done):
    if session.user() is None:
        ui.later(done)
        return

    def got(p):
        def keep():
            _state["last"] = p
            done()
        ui.later(keep)

    api.progress().progress(Net.to(got, lambda s, m: ui.later(done)))


def afterBattle(done):
    """Fetches the progress again and shows what the battle changed, if
    anything: levels gained and achievements unlocked by the battle just
    played."""
    before = _state["last"]

    def compared():
        now = _state["last"]
        if before is None or now is None:
            done()
            return
        unlocked = []
        for a in now.achievements():
            if a.unlocked() and not _wasUnlocked(before, a.id()):
                unlocked.append(a.title())
        gainedXp = now.xp() - before.xp()
        chests = max(0, now.chests() - before.chests())
        levelUp = now.level() > before.level()
        if levelUp or unlocked or chests > 0:
            show(RewardDto("Level up!" if levelUp else "Battle rewards", 0, 0, gainedXp, chests, now.level(),
                           levelUp, unlocked), done)
        else:
            done()

    refresh(compared)


def show(r, done):
    """A reward the server just granted, shown with the hero cheering."""
    telemetry.screen("levelUp" if r.levelUp() else "reward")
    d = Dialog(BoxLayout.y())
    d.setName("rewardDialog")
    d.setDialogUIID("RewardDialog")
    d.getContentPane().setUIID("RewardBody")
    d.getTitleComponent().setUIID("Container")
    # A fade, not the pulsate transition: pulsate scales a snapshot of the
    # dialog whose rounded corners were captured opaque, so it spun in on a
    # white box.
    d.setTransitionInAnimator(CommonTransitions.createFade(250))
    d.setTransitionOutAnimator(CommonTransitions.createFade(200))
    d.setDisposeWhenPointerOutOfBounds(False)
    # Wraps rather than truncating "Training co...".
    title = ui.text(r.title(), "LevelUpTitle" if r.levelUp() else "RewardTitle")
    title.setTextBlockAlign(Component.CENTER)
    d.add(title)
    user = session.user()
    hero = cardart.heroOf(None if user is None else user.username())
    art = cardart.hero(hero, CN.convertToPixels(17 if r.levelUp() else 16))
    d.add(FlowLayout.encloseCenter(Label(art, "RewardHero")))
    if r.levelUp():
        d.add(FlowLayout.encloseCenter(Label("Level " + str(r.level()), "LevelBadgeBig")))
    items = Container(FlowLayout(Component.CENTER))
    if r.coins() > 0:
        items.add(_chip(FontImage.MATERIAL_MONETIZATION_ON, "+" + str(r.coins()), "RewardCoins"))
    if r.gems() > 0:
        items.add(_chip(FontImage.MATERIAL_DIAMOND, "+" + str(r.gems()), "RewardGems"))
    if r.xp() > 0:
        items.add(_chip(FontImage.MATERIAL_STAR, "+" + str(r.xp()) + " XP", "RewardXp"))
    if r.chests() > 0:
        items.add(_chip(FontImage.MATERIAL_INVENTORY_2, "+" + str(r.chests()) + " chest", "RewardChest"))
    d.add(items)
    if r.unlocked() is not None:
        for a in r.unlocked():
            l = Label("Achievement: " + a, "RewardAchievement")
            l.setMaterialIcon(FontImage.MATERIAL_MILITARY_TECH)
            d.add(FlowLayout.encloseCenter(l))

    def collect(e):
        d.dispose()
        session.refreshUser(lambda: ui.later(done), lambda s, m: ui.later(done))

    d.add(ui.wood("Collect", "collectReward", collect))
    # A scrolling body: showPacked clamped the height first, and the last
    # child -- the button -- absorbed the shortfall.
    d.getContentPane().setScrollableY(True)
    # A wrapping title packs to its narrowest, so an empty strut gives the
    # card its width.
    strut = Label("", "Container")
    strut.setPreferredW(min(CN.convertToPixels(70), CN.getDisplayWidth() - CN.convertToPixels(16)))
    strut.setPreferredH(1)
    d.add(strut)
    d.showPacked(BorderLayout.CENTER, True)


def nextLevelHint(p):
    """A short line under a celebration: how far the player is from the next
    level."""
    return ui.text(str(p.levelEnd() - p.xp()) + " XP to level " + str(p.level() + 1), "Muted")


def _chip(icon, text, uiid):
    l = Label(text, uiid)
    l.setMaterialIcon(icon)
    return l


def _wasUnlocked(p, id):
    for a in p.achievements():
        if a.id() == id:
            return a.unlocked()
    return False
