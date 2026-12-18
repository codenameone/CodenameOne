"""Scheduling a live class: when, how long, how many seats, at what price."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Display, Label
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.spinner import Picker
from java.com.codenameone.examples.lingo.api import Languages, LiveDraftDto
from java.java.lang import System
from java.java.util import Date

from lingo.learn import kit
from lingo.net import api
from lingo.studio import courseeditor
from lingo.ui import lang, ui


def show(previous):
    from lingo.studio import studiohome
    f = ui.form(lang.tr("Schedule a class"), "ScheduleLive")
    ui.back(f, previous)
    page = ui.page()
    title = ui.field(page, lang.tr("Title"), "live-title", lang.tr("Rolling your R, live"))
    chosen = [courseeditor.LANGUAGES[0], "A2", "45", "0", "8"]

    def setter(i):
        def put(v):
            chosen[i] = v

        return put

    page.add(Label(lang.tr("Starts"), "LnLabel"))
    when = Picker()
    when.setType(Display.PICKER_TYPE_DATE_AND_TIME)
    when.setDate(Date(System.currentTimeMillis() + 86400000))
    when.setUIID("LnField")
    when.setName("live-when")
    page.add(when)
    page.add(Label(lang.tr("Language"), "LnLabel"))
    page.add(ui.choice("live-language", [Languages.name(c) for c in courseeditor.LANGUAGES], courseeditor.LANGUAGES,
                       chosen[0], setter(0), 3))
    page.add(Label(lang.tr("Level"), "LnLabel"))
    page.add(ui.choice("live-level", courseeditor.LEVELS, courseeditor.LEVELS, chosen[1], setter(1)))
    page.add(Label(lang.tr("Length"), "LnLabel"))
    page.add(ui.choice("live-minutes", ["30 min", "45 min", "60 min"], ["30", "45", "60"], chosen[2], setter(2)))
    page.add(Label(lang.tr("Seat price"), "LnLabel"))
    page.add(ui.choice("live-price", [kit.money(int(p)) for p in courseeditor.PRICES], courseeditor.PRICES,
                       chosen[3], setter(3)))
    page.add(Label(lang.tr("Seats"), "LnLabel"))
    page.add(ui.choice("live-seats", ["4", "8", "12"], ["4", "8", "12"], chosen[4], setter(4)))

    def scheduled(s):
        ui.say(lang.tr("Scheduled. Learners can book seats now."))
        studiohome.back()

    def save(e):
        if len(title.getText().strip()) < 3:
            ui.say(lang.tr("Give the class a title"))
            return
        api.studio().schedule(LiveDraftDto(title.getText().strip(), chosen[0], chosen[1], when.getDate().getTime(),
                                           int(chosen[2]), int(chosen[3]), int(chosen[4])),
                              Net.to(scheduled, ui.fail))

    page.add(ui.primary(lang.tr("Schedule"), "save-live", save))
    f.add(BorderLayout.CENTER, page)
    f.show()
