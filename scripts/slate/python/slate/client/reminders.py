"""Keeps the calendar entries the app added in step with the appointments: one
that moved is moved, one that is gone is removed."""
from java.com.codename1.appkit import Net

from slate.calendar import devicecalendar
from slate.client import appointments
from slate.net import api

_ALARM_MINUTES = 60


def resumed():
    # The lifecycle can report the app in front before the first screen has
    # connected the clients.
    if api.appointments() is None or not devicecalendar.canWrite():
        return
    api.appointments().upcoming(Net.to(_reconcile, lambda status, message: None))


def changed(moved):
    if devicecalendar.added(moved.id()):
        devicecalendar.save(moved, moved.serviceName() + " " + appointments.with_(moved), _ALARM_MINUTES,
                            lambda ok: None)


def clear():
    devicecalendar.removeAll()


def _reconcile(upcoming):
    for id in list(devicecalendar.owned()):
        a = _find(upcoming, id)
        if a is None or not appointments.upcoming(a):
            devicecalendar.remove(id)
        else:
            changed(a)


def _find(upcoming, id):
    for a in upcoming:
        if a.id() == id:
            return a
    return None
