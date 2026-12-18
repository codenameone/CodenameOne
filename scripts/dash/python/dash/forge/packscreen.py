"""A published pack: its levels to play or race, sharing it, remixing it,
and rating or reporting someone else's."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import ShareButton
from java.com.codename1.ui import Command, Dialog, Display, FontImage, TextField
from java.com.codenameone.examples.dash.api import ForkDto, PackReportDto, RateDto
from java.com.codenameone.examples.dash.rules.forge import PackCodec

from dash import appconfig
from dash.forge import fields
from dash.net import api, session
from dash.run import levels
from dash.ui import ui


def show(id):
    def got(dto):
        api.forge().stars(id, Net.to(lambda stars: ui.later(lambda: _show(dto, stars)), ui.failed))

    api.forge().pack(id, Net.to(got, ui.failed))


def _show(dto, stars):
    from dash.forge import forgehome, packeditor
    s = dto.summary()
    try:
        pack = PackCodec.read(dto.content())
    except ValueError as e:
        ui.failed(0, "That pack could not be read: " + str(e))
        return
    levels.remember(pack)
    won = {m.levelId(): m.stars() for m in stars}
    f = ui.form(s.name(), "pack")
    ui.back(f, lambda: forgehome.show("official" if s.official() else "popular"))
    f.add(ui.label("by " + s.author() + ("   Official" if s.official() else ""), "ForgeByline"))
    if s.description():
        f.add(ui.text(s.description(), "ForgeHelpText"))
    if s.pendingAssets():
        f.add(ui.text("Some of this pack's files are waiting for a moderator. Friends with the link can play "
                      "it now; it is listed for everyone once they are approved.", "ForgeHelpText"))
    f.add(ui.label("Levels", "SectionTitle"))
    for l in pack.levels:
        f.add(_level(pack, l, won.get(l.id, 0)))
    f.add(ui.label("Share", "SectionTitle"))
    share = ShareButton()
    share.setText("Send to a friend")
    share.setUIID("PrimaryButton")
    share.setMaterialIcon(FontImage.MATERIAL_SHARE)
    share.setName("sharePack")
    share.setTextToShare('Play "' + s.name() + '" in Dash: ' + appconfig.packLink(s.id()))
    f.add(share)

    def copy(e):
        Display.getInstance().copyToClipboard(appconfig.packLink(s.id()))
        ui.toast("Copied")

    f.add(ui.row(ui.secondary("Copy the link", "copyPack", copy),
                 ui.secondary("Remix", "remixPack", lambda e: _remix(s))))
    user = session.user()
    me = "" if user is None else user.username()
    if me == s.owner():
        f.add(ui.secondary("Edit", "editPack", lambda e: packeditor.open(s.id())))
    else:
        f.add(ui.row(ui.secondary("Rate", "ratePack", lambda e: _rate(s)),
                     ui.secondary("Report", "reportPack", lambda e: _report(s))))
    f.show()


def _level(pack, l, stars):
    from dash.ui import levelsform, racelobby, runform, scoresform
    p = levels.of(pack, l.id)
    ref = pack.id + "/" + l.id
    back = lambda: show(pack.id)
    return levelsform.card(l, stars,
                           lambda e: runform.solo(p, l.contentHash(), "solo", None, back),
                           "Race friends", FontImage.MATERIAL_GROUPS, lambda e: racelobby.host(ref),
                           lambda e: scoresform.show(ref, back))


def _remix(s):
    from dash.forge import packeditor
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

    d.add(ui.primary("Rate", "rateSend", send))
    d.show()


def _report(s):
    why = TextField("", "What is wrong with it?")
    why.setName("reportReason")
    if Dialog.show("Report", why, [Command("Report"), Command("Cancel")]).getCommandName() == "Report":
        api.forge().report(PackReportDto(s.id(), why.getText()), Net.to(lambda r: ui.toast("Reported"), ui.failed))
