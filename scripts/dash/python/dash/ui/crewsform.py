"""Crews: small groups with a code, their own party and their own board."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import ShareButton
from java.com.codename1.ui import Container, Label, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codenameone.examples.dash.api import CrewCreateDto
from java.com.codenameone.examples.dash.rules import Content

from dash.net import api, session
from dash.ui import nav, ui


def _again(result):
    ui.later(show)


def show():
    f = ui.form("Crews", "crews")
    ui.back(f, nav.home)
    lst = ui.column()
    f.add(ui.centeredColumn(lst))
    name = TextField("", "New crew name", 24, TextField.ANY)
    name.setName("crewName")
    code = TextField("", "Crew code", 12, TextField.ANY)
    code.setName("crewCode")

    def create(e):
        if name.getText().strip():
            api.game().createCrew(CrewCreateDto(name.getText().strip()), Net.to(_again, ui.failed))

    def join(e):
        if code.getText().strip():
            api.game().joinCrew(code.getText().strip().upper(), Net.to(_again, ui.failed))

    make = ui.column(ui.label("Start a crew", "SectionTitle"), name,
                     ui.primary("Create", "createCrew", create),
                     ui.label("Join a crew", "SectionTitle"), code,
                     ui.secondary("Join", "joinCrew", join))
    f.add(ui.centeredColumn(make))

    def got(crews):
        def fill():
            if crews.isEmpty():
                lst.add(ui.text("No crew yet. Start one, or ask a friend for theirs.", "Empty"))
            for c in crews:
                lst.add(_card(c))
            f.revalidate()
        ui.later(fill)

    api.game().crews(Net.to(got, ui.failed))
    f.show()


def _card(c):
    from dash.ui import racelobby, scoresform
    card = Container(BorderLayout())
    card.setUIID("QuestCard")
    card.setName("crew-" + c.code())
    text = Container(BoxLayout.y())
    text.add(Label(c.name() + "   " + c.code(), "QuestTitle"))
    text.add(ui.text(", ".join(str(n) for n in c.names()), "QuestReward"))
    card.add(BorderLayout.CENTER, text)
    share = ShareButton()
    share.setText("Share")
    share.setUIID("DialogButton")
    share.setTextToShare("Join my crew in Dash: code " + c.code())
    card.add(BorderLayout.SOUTH, ui.row(
        ui.button("Party", "ClaimButton", "crewParty-" + c.code(), lambda e: racelobby.host(None, c.code())),
        ui.button("Board", "DialogButton", "crewBoard-" + c.code(),
                  lambda e: scoresform.show(Content.CAUSEWAY, show)),
        share,
        ui.button("Leave", "DialogButton", "leaveCrew-" + c.code(),
                  lambda e: api.game().leaveCrew(c.code(), Net.to(_again, ui.failed)))))
    if session.user() is not None and session.user().username() == c.owner():
        text.add(Label("You started this crew", "XpText"))
    return card
