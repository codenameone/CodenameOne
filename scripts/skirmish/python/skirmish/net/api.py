"""The server, as the game calls it: implementations the build generated from
the interfaces in ``shared``, whose other half the server implements."""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.skirmish.api import (AccountApi, AdminApi, ForgeApi, GameApi, ProgressApi,
                                                    ShopApi, SocialApi)

_account = None
_game = None
_shop = None
_admin = None
_progress = None
_forge = None
_social = None


def connect(baseUrl):
    global _account, _game, _shop, _admin, _progress, _forge, _social
    _account = RestClients.create(AccountApi, baseUrl)
    _game = RestClients.create(GameApi, baseUrl)
    _shop = RestClients.create(ShopApi, baseUrl)
    _admin = RestClients.create(AdminApi, baseUrl)
    _progress = RestClients.create(ProgressApi, baseUrl)
    _forge = RestClients.create(ForgeApi, baseUrl)
    _social = RestClients.create(SocialApi, baseUrl)


def account():
    return _account


def game():
    return _game


def shop():
    return _shop


def admin():
    return _admin


def progress():
    return _progress


def forge():
    return _forge


def social():
    return _social
