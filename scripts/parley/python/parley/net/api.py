"""The server, as the app calls it: implementations the build generated from
the interfaces in ``shared``, whose other half the server implements. Nothing
else in the app builds a URL."""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.parley.api import (AccountApi, AdminApi, BridgeApi, CallApi, ContactApi,
                                                      ConversationApi, DeviceApi, MediaApi, MessageApi)

_clients = {}


def connect(baseUrl):
    _clients["account"] = RestClients.create(AccountApi, baseUrl)
    _clients["admin"] = RestClients.create(AdminApi, baseUrl)
    _clients["bridges"] = RestClients.create(BridgeApi, baseUrl)
    _clients["calls"] = RestClients.create(CallApi, baseUrl)
    _clients["contacts"] = RestClients.create(ContactApi, baseUrl)
    _clients["conversations"] = RestClients.create(ConversationApi, baseUrl)
    _clients["devices"] = RestClients.create(DeviceApi, baseUrl)
    _clients["media"] = RestClients.create(MediaApi, baseUrl)
    _clients["messages"] = RestClients.create(MessageApi, baseUrl)


def account():
    return _clients["account"]


def admin():
    return _clients["admin"]


def bridges():
    return _clients["bridges"]


def calls():
    return _clients["calls"]


def contacts():
    return _clients["contacts"]


def conversations():
    return _clients["conversations"]


def devices():
    return _clients["devices"]


def media():
    return _clients["media"]


def messages():
    return _clients["messages"]
