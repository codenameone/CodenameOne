"""The generated REST clients, one per contract in the shared module, all
pointed at the server ``session`` is using."""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.tells.api import (AccountApi, AdminApi, FriendsApi, PlayApi, ProgressApi,
                                                     RunApi, ShopApi)

_account = None
_runs = None
_friends = None
_shop = None
_progress = None
_admin = None
_play = None


def connect(baseUrl):
    global _account, _runs, _friends, _shop, _progress, _admin, _play
    _account = RestClients.create(AccountApi, baseUrl)
    _runs = RestClients.create(RunApi, baseUrl)
    _friends = RestClients.create(FriendsApi, baseUrl)
    _shop = RestClients.create(ShopApi, baseUrl)
    _progress = RestClients.create(ProgressApi, baseUrl)
    _admin = RestClients.create(AdminApi, baseUrl)
    _play = RestClients.create(PlayApi, baseUrl)


def account():
    return _account


def runs():
    return _runs


def friends():
    return _friends


def shop():
    return _shop


def progress():
    return _progress


def admin():
    return _admin


def play():
    return _play
