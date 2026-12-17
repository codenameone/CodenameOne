"""A published pack: its campaigns, the missions in order with the stars
already won, and what a player can do with it -- play, rate, remix, share."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import ShareButton
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import Command, Dialog, Display, FontImage, TextField
from java.com.codenameone.examples.skirmish.api import ForkDto, PackReportDto, RateDto
from java.com.codenameone.examples.skirmish.rules.forge import PackCodec

from skirmish import appconfig
from skirmish.forge import fields
from skirmish.net import api, session
from skirmish.ui import ui


def show(id):
    def got(dto):
        api.forge().stars(id, Net.to(lambda stars: ui.later(lambda: _show(dto, stars)), ui.failed))

    api.forge().pack(id, Net.to(got, ui.failed))


def _show(dto, stars):
    from skirmish.forge import forgehome, packeditor
    s = dto.summary()
    try:
        pack = PackCodec.read(dto.content())
    except ValueError as e:
        ui.failed(0, "That pack could not be read: " + str(e))
        return
    won = {m.missionId(): m.stars() for m in stars}
    f = ui.form(s.name(), "pack")
    ui.back(f, lambda: forgehome.show("official" if s.official() else "popular"))
    f.add(ui.label("by " + s.author() + ("   Official" if s.official() else ""), "ForgeByline"))
    if s.description():
        f.add(ui.text(s.description(), "ForgeHelpText"))
    if s.pendingAssets():
        f.add(ui.text("Some of this pack's files are waiting for a moderator. Friends with the link can play "
                      "it now; it is listed for everyone once they are approved.", "ForgeHelpText"))
    listed = [False] * pack.missions.size()
    for c in pack.campaigns:
        f.add(ui.label(c.name, "SectionTitle"))
        if len(c.intro) > 0:
            f.add(ui.text(c.intro, "ForgeHelpText"))
        got = [won.get(c.missions.get(i), 0) for i in range(c.missions.size())]
        for i in range(c.missions.size()):
            m = pack.mission(c.missions.get(i))
            if m is None:
                continue
            listed[pack.missions.indexOf(m)] = True
            f.add(_mission(pack, m, got[i], c.isOpen(i, got), dto))
        if len(got) > 0 and got[-1] > 0 and len(c.outro) > 0:
            f.add(ui.text(c.outro, "ForgeHelpText"))
    header = False
    for i in range(pack.missions.size()):
        if not listed[i]:
            if not header:
                f.add(ui.label("Missions" if pack.campaigns.isEmpty() else "More missions", "SectionTitle"))
                header = True
            m = pack.missions.get(i)
            f.add(_mission(pack, m, won.get(m.id, 0), True, dto))
    f.add(ui.label("Share", "SectionTitle"))
    share = ShareButton()
    share.setText("Send to a friend")
    share.setUIID("WoodButton")
    # The share icon ShareButton brings is drawn on white; a material icon
    # takes the button's own colours.
    share.setMaterialIcon(FontImage.MATERIAL_SHARE)
    share.setName("sharePack")
    share.setTextToShare('Play "' + s.name() + '" in Skirmish: ' + appconfig.packLink(s.id()))
    f.add(share)

    def copy(e):
        Display.getInstance().copyToClipboard(appconfig.packLink(s.id()))
        ui.toast("Copied")

    f.add(ui.row(ui.stone("Copy the link", "copyPack", copy),
                 ui.stone("Remix", "remixPack", lambda e: _remix(s))))
    user = session.user()
    me = "" if user is None else user.username()
    if me == s.owner():
        f.add(ui.stone("Edit", "editPack", lambda e: packeditor.open(s.id())))
    else:
        f.add(ui.row(ui.stone("Rate", "ratePack", lambda e: _rate(s)),
                     ui.stone("Report", "reportPack", lambda e: _report(s))))
    f.show()


def _mission(pack, m, stars, open_, dto):
    from skirmish.forge import missionplay
    b = MultiButton(m.name)
    b.setUIID("HistoryRow")
    b.setUIIDLine1("HistoryWin" if open_ else "HistoryDraw")
    b.setTextLine2(starText(stars) + "   " + m.briefing if open_ else "Locked: win the mission before it first")
    b.setName("mission-" + m.id)
    b.setEnabled(open_)
    b.addActionListener(lambda e: missionplay.start(pack, m.id, False, lambda: show(pack.id)))
    return b


def starText(stars):
    return "".join("*" if i < stars else "-" for i in range(3))


def _remix(s):
    from skirmish.forge import packeditor
    name = TextField(fields.slug("my-" + s.id(), "my-pack"))
    name.setName("remixId")
    if Dialog.show("Remix", name, [Command("Remix"), Command("Cancel")]).getCommandName() == "Remix":
        api.forge().fork(s.id(), ForkDto(name.getText()),
                         Net.to(lambda made: ui.later(lambda: packeditor.open(made.id())), ui.failed))


def _rate(s):
    choices = ["1 star", "2 stars", "3 stars", "4 stars", "5 stars"]
    d = Dialog("Rate " + s.name())
    picked = [5]

    def pick(v):
        picked[0] = v + 1

    d.add(fields.choice("Rating", "rating", choices, 4, pick))

    def send(e):
        d.dispose()
        api.forge().rate(RateDto(s.id(), picked[0]), Net.to(lambda r: ui.toast("Thanks for rating"), ui.failed))

    d.add(ui.wood("Rate", "rateSend", send))
    d.show()


def _report(s):
    why = TextField("", "What is wrong with it?")
    why.setName("reportReason")
    if Dialog.show("Report", why, [Command("Report"), Command("Cancel")]).getCommandName() == "Report":
        api.forge().report(PackReportDto(s.id(), why.getText()), Net.to(lambda r: ui.toast("Reported"), ui.failed))
