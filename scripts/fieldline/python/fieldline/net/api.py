"""The server, as the app calls it.

Each of these is an implementation the build generated from an interface in
the ``shared`` module. The server implements the other half of the same
interface, so a path or a field that changes on one side stops the other
from compiling.
"""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.fieldline.api import AccountApi, AdminApi, DispatchApi, FieldApi, GeoApi

_account = None
_field = None
_dispatch = None
_geo = None
_admin = None


def connect(baseUrl):
    global _account, _field, _dispatch, _geo, _admin
    _account = RestClients.create(AccountApi, baseUrl)
    _field = RestClients.create(FieldApi, baseUrl)
    _dispatch = RestClients.create(DispatchApi, baseUrl)
    _geo = RestClients.create(GeoApi, baseUrl)
    _admin = RestClients.create(AdminApi, baseUrl)


def account():
    return _account


def field():
    """The technician's calls: the day, each job, availability, the assistant."""
    return _field


def dispatch():
    """The dispatcher's calls: the board and the scheduler."""
    return _dispatch


def admin():
    """The admin's calls: accounts and the crew's limits."""
    return _admin


def geo():
    return _geo
