"""What an appointment says about itself, in words."""
from java.java.lang import System

from slate.ui import lang

HELD = "HELD"
CONFIRMED = "CONFIRMED"
COMPLETED = "COMPLETED"
NO_SHOW = "NO_SHOW"
CANCELLED = "CANCELLED"


def with_(a):
    """"with Riley, Sam": the providers of ``a``."""
    names = []
    for p in (a.parties() or []):
        if p.kind() == "PROVIDER":
            names.append(p.name())
    return "" if not names else lang.tr("with {0}", ", ".join(names))


def providerRef(a):
    for p in (a.parties() or []):
        if p.kind() == "PROVIDER":
            return p.ref()
    return ""


def upcoming(a):
    return (a.state() == CONFIRMED or a.state() == HELD) and a.end() > System.currentTimeMillis()


def state(a):
    s = a.state()
    if s == HELD:
        return lang.tr("Held for you")
    if s == CONFIRMED:
        return lang.tr("Booked")
    if s == COMPLETED:
        return lang.tr("Done")
    if s == NO_SHOW:
        return lang.tr("Missed")
    return lang.tr("Cancelled")


def payment(a):
    p = a.paymentState()
    if p == "PENDING":
        return lang.tr("Deposit held a few days before")
    if p == "AUTHORIZED":
        return lang.tr("Deposit held on your card")
    if p == "CAPTURED":
        return lang.tr("Deposit charged")
    if p == "RELEASED":
        return lang.tr("Deposit released")
    if p == "FAILED":
        return lang.tr("The deposit could not be held")
    return lang.tr("Pay on the day")
