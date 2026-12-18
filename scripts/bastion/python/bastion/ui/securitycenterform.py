"""What protects the account on this device, read from the app as it runs."""
from java.com.codename1.ui import Label

from bastion.security import securitystatus
from bastion.ui import lang, ui


def show(back):
    screen = ui.form("Security Center", back)
    screen.add(ui.muted(lang.tr("What protects your account on this device. "
                                "Nothing here is decoration: each line is read from the app as it runs.")))
    group = None
    for item in securitystatus.items():
        if item.group != group:
            group = item.group
            screen.add(Label(lang.tr(group), "BnLabel"))
        screen.add(ui.row(lang.tr(item.name), lang.tr(item.detail, *item.values),
                          lang.tr(stateName(item.state)), _stateStyle(item.state), None))
    ui.show(screen, False)


def stateName(state):
    if state == securitystatus.ACTIVE:
        return "Active"
    if state == securitystatus.SIMULATOR:
        return "Not in simulator"
    if state == securitystatus.CLOUD_BUILD:
        return "Cloud build"
    if state == securitystatus.WARNING:
        return "Warning"
    return "Off"


def _stateStyle(state):
    if state == securitystatus.ACTIVE:
        return "BnBadgeGood"
    if state == securitystatus.WARNING:
        return "BnBadgeBad"
    return "BnBadgeWarn"
