"""The server, as the app calls it: implementations the build generated from
the interfaces in ``shared``, whose other half the server implements. Nothing
else in the app builds a URL."""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.plaza.api import (AccountApi, AdminApi, FeedApi, ModerationApi, NetworkAdminApi,
                                                     NetworkApi, PostApi, SocialApi)

_account = None
_admin = None
_feed = None
_post = None
_social = None
_network = None
_networkAdmin = None
_moderation = None


def connect(baseUrl):
    global _account, _admin, _feed, _post, _social, _network, _networkAdmin, _moderation
    _account = RestClients.create(AccountApi, baseUrl)
    _admin = RestClients.create(AdminApi, baseUrl)
    _feed = RestClients.create(FeedApi, baseUrl)
    _post = RestClients.create(PostApi, baseUrl)
    _social = RestClients.create(SocialApi, baseUrl)
    _network = RestClients.create(NetworkApi, baseUrl)
    _networkAdmin = RestClients.create(NetworkAdminApi, baseUrl)
    _moderation = RestClients.create(ModerationApi, baseUrl)


def account():
    """Registration, the account, its preferences and push devices."""
    return _account


def admin():
    return _admin


def feed():
    return _feed


def post():
    return _post


def social():
    return _social


def network():
    return _network


def networkAdmin():
    return _networkAdmin


def moderation():
    return _moderation
