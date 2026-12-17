"""Invite a friend: the player's link, what an invite pays, and everyone who
joined through it.

The link itself is made on the device by Codename One's invite links
(``friends.share``); the server only knows the code inside it, and pays both
players once the friend has played a battle."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from skirmish.engage import friends, telemetry
from skirmish.net import api
from skirmish.ui import nav, ui


def show():
    f = ui.form("Friends", "friends")
    ui.back(f, nav.home)
    telemetry.screen("friends")
    col = ui.column()
    f.add(ui.centeredColumn(col))
    f.show()

    def gotFriends(lst):
        def fill():
            _fillFriends(col, lst)
            f.revalidate()
        ui.later(fill)

    def gotInvite(mine):
        def fill():
            _fillInvite(col, mine)
            f.revalidate()
            api.social().friends(Net.to(gotFriends, ui.failed))
        ui.later(fill)

    api.social().invite(Net.to(gotInvite, ui.failed))


def _fillInvite(col, mine):
    col.add(ui.label("Invite a friend", "SectionTitle"))
    col.add(ui.text("Your friend starts with " + str(mine.friendCoins()) + " coins. When they have played "
                    "their first battle, you get " + str(mine.inviterCoins()) + " coins, for up to "
                    + str(mine.maxRewarded()) + " friends.", "ForgeHelpText"))
    code = ui.label(mine.code(), "InviteCode")
    code.setName("inviteCode")
    col.add(ui.centered(code))
    col.add(ui.wood("Invite friends", "inviteButton", lambda e: friends.share(mine)))
    count = ui.label(str(mine.joined()) + " joined, " + str(mine.rewarded()) + " rewarded", "ArenaName")
    count.setName("inviteCount")
    col.add(count)


def _fillFriends(col, lst):
    col.add(ui.label("Joined through you", "SectionTitle"))
    if lst.isEmpty():
        col.add(ui.label("Nobody yet. Share your link!", "Empty"))
        return
    for d in lst:
        c = Container(BorderLayout())
        c.setUIID("AchievementRow")
        icon = Label("", "Container")
        icon.setIcon(FontImage.createMaterial(
            FontImage.MATERIAL_MONETIZATION_ON if d.rewarded() else FontImage.MATERIAL_HOURGLASS_EMPTY,
            "RewardAchievement" if d.rewarded() else "XpText", 6))
        c.add(BorderLayout.WEST, icon)
        text = Container(BoxLayout.y())
        text.add(Label(d.displayName(), "QuestTitle"))
        text.add(Label(str(d.trophies()) + " trophies, "
                       + ("has played" if d.state() == "played" else "has not played yet"), "XpText"))
        c.add(BorderLayout.CENTER, text)
        col.add(c)
