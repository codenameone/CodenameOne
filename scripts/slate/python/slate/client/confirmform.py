"""Confirming a held time: the price, the deposit, a note, and the clock that
says how long the hold lasts."""
from java.com.codename1.appkit import Net
from java.com.codename1.ui import Container, FontImage, Label, TextArea
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.util import UITimer
from java.com.codenameone.examples.slate.api import CancelDto, ConfirmDto
from java.java.lang import System

from slate import telemetry
from slate.client import appointments, times
from slate.net import api
from slate.ui import lang, layouts, ui


class ConfirmForm:
    def __init__(self, previous, host, pane, held, service):
        self.held = held
        self.countdown = Label("", "SvCaption")
        self.method = Label("", "SvText")
        self.page = ui.page()
        self.chosen = None
        self.policy = None
        self.ticking = None
        self.done = False
        if pane is None:
            self.form = ui.form("Confirm", "Confirm")

            def leave():
                self.letGo()
                previous.showBack()

            ui.back(self.form, leave)
        else:
            self.form = host
        page = self.page
        self.countdown.setName("countdown")
        page.add(ui.label(held.serviceName(), "SvTitle"))
        page.add(ui.text(ui.weekday(held.start()) + ui.DOT + times.clock(held.start()) + " - "
                         + times.clock(held.end()), "SvHeading"))
        who = appointments.with_(held)
        if len(who) > 0:
            page.add(ui.text(who, "SvText"))
        page.add(ui.text(lang.tr("Online") if held.online() else held.locationName(), "SvText"))
        page.add(self.countdown)
        ui.section(page, "Payment")
        page.add(ui.fact("Price", ui.money(held.priceCents(), held.currency())))
        deposit = Container(BoxLayout.y())
        page.add(deposit)
        if held.depositCents() > 0:
            from slate.pay import walletform
            self.method.setName("method")

            def picked(p):
                self.chosen = p
                self._showMethod()
                self.form.showBack()

            page.add(ui.tap(ui.row(FontImage.MATERIAL_CREDIT_CARD, "Pay the deposit with", None, self.method),
                            "pick-method",
                            lambda e: walletform.pick(self.form, "" if self.chosen is None else self.chosen.id(),
                                                      picked)))
            api.payments().methods(Net.to(self._defaultMethod, ui.fail))

        def policyRead(p):
            self.policy = p
            deposit.removeAll()
            deposit.add(ui.text(self._terms(p), "SvSmall"))
            ui.relayout(deposit)

        api.business().policy(Net.to(policyRead, ui.fail))
        note = TextArea("", 3, 24)
        note.setUIID("SvField")
        note.setName("note")
        if service is not None and service.intakePrompt() is not None and len(service.intakePrompt()) > 0:
            note.setHint(service.intakePrompt())
        else:
            note.setHint(lang.tr("Anything to tell them before you arrive?"))
        ui.section(page, "Note")
        page.add(note)
        page.add(ui.primary("Confirm booking", "confirm", lambda e: self._confirm(note.getText())))
        if pane is None:
            layouts.broaden(page)
            self.form.add(BorderLayout.CENTER, page)
        else:
            page.setName("confirm-pane")
            pane.removeAll()
            pane.add(BorderLayout.CENTER, page)
            layouts.dress(pane)
            ui.relayout(pane)

    def _terms(self, p):
        held = self.held
        out = []
        if held.depositCents() > 0:
            deposit = ui.money(held.depositCents(), held.currency())
            # Whole sentences, not a sentence and a tail: a translation may need
            # the words in another order.
            if held.start() - System.currentTimeMillis() > 6 * times.DAY:
                out.append(lang.tr("A deposit of {0} is held on your card a few days before the appointment.",
                                   deposit))
            else:
                out.append(lang.tr("A deposit of {0} is held on your card now.", deposit))
            out.append(" ")
        if p.cancelHours() > 0:
            out.append(lang.tr("Cancel free of charge up to {0} hours before.", str(p.cancelHours())))
            if held.depositCents() > 0:
                out.append(" " + lang.tr("Later than that, the deposit is kept."))
        if p.noShowFeePercent() > 0:
            out.append(" " + lang.tr("Not coming at all costs {0}% of the price.", str(p.noShowFeePercent())))
        return "".join(out)

    def _defaultMethod(self, methods):
        for m in methods:
            if m.isDefault():
                self.chosen = m
        if self.chosen is None and len(methods) > 0:
            self.chosen = methods[0]
        self._showMethod()

    def _showMethod(self):
        from slate.pay import walletform
        self.method.setText(lang.tr("Add a card") if self.chosen is None else walletform.label(self.chosen))
        ui.relayout(self.page)

    def tick(self):
        def timer():
            left = self.held.holdExpiresAt() - System.currentTimeMillis()
            if left <= 0:
                self.ticking.cancel()
                self.countdown.setText(lang.tr("The hold ran out. Go back and pick the time again."))
            else:
                seconds = left // 1000
                rest = seconds % 60
                self.countdown.setText(lang.tr("Held for you for {0}:{1}", str(seconds // 60),
                                               "0" + str(rest) if rest < 10 else str(rest)))
            self.countdown.getParent().revalidateLater()

        self.ticking = UITimer.timer(1000, True, self.form, timer)

    def _confirm(self, note):
        from slate.client import bookedform
        methodId = self.chosen.id() if self.held.depositCents() > 0 and self.chosen is not None else ""

        def booked(b):
            self.done = True
            if self.ticking is not None:
                self.ticking.cancel()
            telemetry.booked(b.depositCents() > 0)
            bookedform.show(b, self.policy)

        api.appointments().confirm(self.held.id(), ConfirmDto(methodId, note, None), Net.to(booked, ui.fail))

    def letGo(self):
        if self.done:
            return
        if self.ticking is not None:
            self.ticking.cancel()
        api.appointments().cancel(self.held.id(), CancelDto("Changed my mind"),
                                  Net.to(lambda gone: None, lambda status, message: None))


def show(previous, held, service):
    confirm = ConfirmForm(previous, None, None, held, service)
    confirm.form.show()
    confirm.tick()


def beside(book, pane, held, service):
    confirm = ConfirmForm(book, book, pane, held, service)
    confirm.tick()
    return confirm
