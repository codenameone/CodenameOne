"""Rewards: the card that pops after a run that earned something -- a level,
an achievement, a chest -- and the player's progress it is worked out from.
The server decides every reward; the card only shows the difference."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Component, Container, Dialog, FontImage, Label
from java.com.codename1.ui.animations import CommonTransitions
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout
from java.com.codenameone.examples.dash.api import RewardDto

from dash.engage import telemetry
from dash.net import api, session
from dash.ui import kit, portraits, ui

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


def afterRun(done, host=None):
    """Fetches the progress again and shows what the run changed, if anything.
    ``host(card)`` shows the card in place (the result screen) and returns
    what closes it; without one it is a dialog."""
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
            show(RewardDto("Level up!" if levelUp else "Run rewards", 0, 0, gainedXp, chests, now.level(),
                           levelUp, unlocked), done, host)
        else:
            done()

    refresh(compared)


def show(r, done, host=None):
    telemetry.screen("levelUp" if r.levelUp() else "reward")
    d = Container(BoxLayout.y())
    d.setName("rewardDialog")
    d.setUIID("RewardBody" if host is None else "RewardCard")
    title = ui.text(r.title(), "LevelUpTitle" if r.levelUp() else "RewardTitle")
    title.setTextBlockAlign(Component.CENTER)
    d.add(title)
    hero = portraits.mine()
    art = portraits.figure(hero, CN.convertToPixels(17 if r.levelUp() else 16))
    prize = portraits.crate(CN.convertToPixels(16), True) if r.chests() > 0 and not r.levelUp() else art
    d.add(kit.burst(prize, 0xd4ff3a if r.levelUp() else 0xffd23a))
    if r.levelUp():
        d.add(FlowLayout.encloseCenter(Label("Level " + str(r.level()), "LevelBadgeBig")))
    items = Container(FlowLayout(Component.CENTER))
    if r.coins() > 0:
        coinsWon = kit.countUp("+", r.coins(), "RewardCoins")
        coinsWon.setMaterialIcon(FontImage.MATERIAL_MONETIZATION_ON)
        # Sized with the icon and the whole number, so counting does not
        # make the row jump.
        coinsWon.setText("+" + str(r.coins()))
        coinsWon.setPreferredSize(None)
        coinsWon.setPreferredSize(coinsWon.getPreferredSize())
        coinsWon.setText("+0")
        items.add(coinsWon)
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
    close = [None]

    def collect(e):
        close[0]()
        session.refreshUser(lambda: ui.later(done), lambda s, m: ui.later(done))

    d.add(ui.primary("Collect", "collectReward", collect))
    strut = Label("", "Container")
    strut.setPreferredW(min(CN.convertToPixels(70), CN.getDisplayWidth() - CN.convertToPixels(16)))
    strut.setPreferredH(1)
    d.add(strut)
    if host is not None:
        close[0] = host(d)
        return
    dlg = Dialog(BorderLayout())
    dlg.setDialogUIID("RewardDialog")
    dlg.getContentPane().setUIID("Container")
    dlg.getTitleComponent().setUIID("Container")
    dlg.setTransitionInAnimator(CommonTransitions.createFade(250))
    dlg.setTransitionOutAnimator(CommonTransitions.createFade(200))
    dlg.setDisposeWhenPointerOutOfBounds(False)
    dlg.getContentPane().setScrollableY(True)
    dlg.add(BorderLayout.CENTER, d)
    close[0] = dlg.dispose
    dlg.showPacked(BorderLayout.CENTER, True)


def nextLevelHint(p):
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
