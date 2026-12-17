"""The side menu and the way home. The screens import one another through
here, inside the functions that open them, since most of them lead to most
of the others."""
from java.com.codename1.ui import FontImage, Label

from bastion.net import session
from bastion.ui import lang, ui

_signedOut = [None]


def install(whenSignedOut):
    _signedOut[0] = whenSignedOut


def _command(bar, title, icon, run):
    bar.addMaterialCommandToSideMenu(lang.tr(title), icon, lambda evt: run())


def menu(form):
    from bastion.ui import (cardsform, consoleform, depositform, exchangeform, payeesform,
                            securitycenterform, settingsform, transferform, withdrawform)
    bar = form.getToolbar()
    user = session.user()
    if user is not None:
        who = user.username() if user.displayName() is None else user.displayName()
        bar.addComponentToSideMenu(Label(who, "BnMenuHeader"))
    _command(bar, "Accounts", FontImage.MATERIAL_ACCOUNT_BALANCE, home)
    _command(bar, "Move money", FontImage.MATERIAL_SWAP_HORIZ, lambda: transferform.show(None, False, home))
    _command(bar, "Payees", FontImage.MATERIAL_PEOPLE, lambda: payeesform.show(None))
    _command(bar, "Cards", FontImage.MATERIAL_CREDIT_CARD, lambda: cardsform.show(None))
    _command(bar, "Exchange", FontImage.MATERIAL_SHOW_CHART, lambda: exchangeform.show(None))
    _command(bar, "Send crypto", FontImage.MATERIAL_CALL_MADE, lambda: withdrawform.show(None, home))
    _command(bar, "Receive crypto", FontImage.MATERIAL_CALL_RECEIVED, lambda: depositform.show(home))
    _command(bar, "Security Center", FontImage.MATERIAL_SECURITY, lambda: securitycenterform.show(home))
    _command(bar, "Settings", FontImage.MATERIAL_SETTINGS, lambda: settingsform.show(None))
    if staff(user):
        _command(bar, "Administration" if user.admin() else "Audit",
                 FontImage.MATERIAL_ADMIN_PANEL_SETTINGS, consoleform.show)
    _command(bar, "Sign out", FontImage.MATERIAL_LOGOUT, signOut)


def staff(user):
    return user is not None and (user.admin() or user.auditor())


def home():
    """A customer's home is the dashboard; staff without accounts of their
    own land on the console."""
    from bastion.ui import consoleform, homeform
    user = session.user()
    if user is not None and not user.customer() and staff(user):
        consoleform.show()
    else:
        homeform.show()


def signOut():
    session.signOut(_signedOut[0])


def form(title, back):
    """A screen with the side menu when it is a top-level one, a back arrow
    when it is not."""
    screen = ui.form(title, back)
    if back is None:
        menu(screen)
    return screen
