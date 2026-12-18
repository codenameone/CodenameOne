"""Why a day has no free time, in words a client can act on."""
from slate.ui import lang


def say(code):
    if code == "TOO_SOON":
        return lang.tr("Bookings need more notice than that.")
    if code == "TOO_FAR":
        return lang.tr("Bookings are not open that far ahead yet.")
    if code == "OUTSIDE_HOURS":
        return lang.tr("Nobody is working that day.")
    if code in ("BOOKED", "TIME_OFF", "CALENDAR"):
        return lang.tr("Everyone is booked that day.")
    if code == "DAY_FULL":
        return lang.tr("That day is fully booked.")
    if code in ("CLIENT_BUSY", "CLIENT_GAP"):
        return lang.tr("You already have an appointment close to every free time.")
    if code == "CLIENT_DAY_FULL":
        return lang.tr("You have booked as many appointments that day as the business allows.")
    if code == "NO_RESOURCE":
        return lang.tr("Every room is in use that day.")
    if code == "NOT_ENOUGH_PROVIDERS":
        return lang.tr("Not enough people are free together that day.")
    if code == "GROUP_FULL":
        return lang.tr("Every group that day is full.")
    return lang.tr("Try another day.")
