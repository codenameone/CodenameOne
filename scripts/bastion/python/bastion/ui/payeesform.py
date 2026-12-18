"""The people the customer pays. A new payee cools off before it can be
paid in full; adding, renaming and removing one is signed."""
from java.com.codename1.ui import Command, Container, Dialog, TextField
from java.com.codename1.ui.layouts import BoxLayout
from java.com.codenameone.examples.bastion.api import NewPayeeDto
from java.java.lang import System

from bastion.net import api, net, session
from bastion.security import requestsigner
from bastion.ui import devicesetup, lang, nav, ui

_TARGET = "/api/payees"


def show(back):
    screen = nav.form("Payees", back)
    content = Container(BoxLayout.y())
    screen.add(content)
    ui.show(screen, True)
    _load(content)


def _load(content):
    ui.loading(content)
    api.banking().payees(net.to(lambda payees: _fill(content, payees),
                                lambda status, message: ui.failed(content, message, lambda: _load(content))))


def _fill(content, payees):
    content.removeAll()
    adding = ui.primary("Add a payee")
    adding.addActionListener(lambda evt: _add(content))
    content.add(adding)
    if len(payees) == 0:
        content.add(ui.empty("No payees yet. Add one by the e-mail address they bank with."))
    now = System.currentTimeMillis()
    for payee in payees:
        cooling = payee.coolingOffUntil() > now
        detail = payee.email() + ("\n" + lang.tr("New payee: limited until {0}", ui.when(payee.coolingOffUntil()))
                                  if cooling else "")
        content.add(ui.row(payee.nickname(), detail, lang.tr("Cooling off" if cooling else "Ready"),
                           "BnBadgeWarn" if cooling else "BnBadgeGood", _manager(content, payee)))
    content.revalidate()


def _manager(content, payee):
    return lambda: _manage(content, payee)


def _add(content):
    email = ui.field("Their e-mail", TextField.EMAILADDR)
    nickname = ui.field("Name to show", TextField.ANY)
    body = Container(BoxLayout.y())
    body.add(email)
    body.add(nickname)
    ok = Command(lang.tr("Add"))
    if Dialog.show(lang.tr("Add a payee"), body, ok, Command(lang.tr("Cancel"))) != ok:
        return
    payee = NewPayeeDto(session.accountName(email.getText()), nickname.getText().strip())

    def added(result):
        ui.toast("Payee added. It is limited while it cools off.")
        _load(content)

    def attempt(failed):
        api.banking().addPayee(requestsigner.sign("POST", _TARGET, None, payee), payee, net.to(added, failed))

    devicesetup.withDevice(attempt, lambda status, message: Dialog.show(
        lang.tr("Not added"), lang.tr(message), lang.tr("OK"), None))


def _manage(content, payee):
    rename = Command(lang.tr("Rename"))
    remove = Command(lang.tr("Remove"))
    picked = Dialog.show(payee.nickname(), payee.email(), rename, remove, Command(lang.tr("Cancel")))

    def failed(status, message):
        Dialog.show(lang.tr("Not changed"), lang.tr(message), lang.tr("OK"), None)

    if picked == rename:
        name = ui.field("Name to show", TextField.ANY)
        name.setText(payee.nickname())
        ok = Command(lang.tr("Save"))
        if Dialog.show(lang.tr("Rename"), name, ok, Command(lang.tr("Cancel"))) == ok:
            renamed = NewPayeeDto(payee.email(), name.getText().strip())

            def attempt(retry):
                api.banking().renamePayee(payee.id(),
                                          requestsigner.sign("PUT", _TARGET + "/" + payee.id(), None, renamed),
                                          renamed, net.to(lambda done: _load(content), retry))

            devicesetup.withDevice(attempt, failed)
    elif picked == remove and ui.confirm(
            "Remove payee", lang.tr("Remove {0}? Adding them again starts a new cooling-off.", payee.nickname()),
            "Remove"):
        def removing(retry):
            api.banking().removePayee(payee.id(), requestsigner.sign("DELETE", _TARGET + "/" + payee.id(), None, None),
                                      net.to(lambda done: _load(content), retry))

        devicesetup.withDevice(removing, failed)
