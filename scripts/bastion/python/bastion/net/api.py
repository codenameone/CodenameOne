"""The server, as the app calls it.

Each of these is an implementation the build generated from an interface in
the ``shared`` module, which the server implements too: a path or a field
that changes on one side stops the other from compiling.
"""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.bastion.api import (AccountApi, AdminApi, AuditApi, BankingApi,
                                                     BooksApi, ExchangeApi, InsightsApi)

_clients = {}


def connect(baseUrl):
    _clients["account"] = RestClients.create(AccountApi, baseUrl)
    _clients["banking"] = RestClients.create(BankingApi, baseUrl)
    _clients["exchange"] = RestClients.create(ExchangeApi, baseUrl)
    _clients["admin"] = RestClients.create(AdminApi, baseUrl)
    _clients["books"] = RestClients.create(BooksApi, baseUrl)
    _clients["audit"] = RestClients.create(AuditApi, baseUrl)
    _clients["insights"] = RestClients.create(InsightsApi, baseUrl)


def account():
    return _clients["account"]


def banking():
    return _clients["banking"]


def exchange():
    return _clients["exchange"]


def admin():
    return _clients["admin"]


def books():
    return _clients["books"]


def audit():
    return _clients["audit"]


def insights():
    return _clients["insights"]
