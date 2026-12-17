"""The server, as the app calls it.

Each of these is an implementation the build generated from an interface in
the ``shared`` module. The server implements the other half of the same
interface, so a path or a field that changes on one side stops the other from
compiling."""
from java.com.codename1.io.rest import RestClients
from java.com.codenameone.examples.lingo.api import AccountApi, AdminApi, CommunityApi, LearnApi, StudioApi

_account = None
_learn = None
_community = None
_studio = None
_admin = None
_base = ""


def connect(baseUrl):
    global _account, _learn, _community, _studio, _admin, _base
    _account = RestClients.create(AccountApi, baseUrl)
    _learn = RestClients.create(LearnApi, baseUrl)
    _community = RestClients.create(CommunityApi, baseUrl)
    _studio = RestClients.create(StudioApi, baseUrl)
    _admin = RestClients.create(AdminApi, baseUrl)
    _base = baseUrl[:-1] if baseUrl.endswith("/") else baseUrl


def account():
    return _account


def learn():
    """Courses, lessons, progress, badges, certificates and the tutor."""
    return _learn


def community():
    """Questions, live tutorials and paying creators."""
    return _community


def studio():
    """A creator's courses, recordings and live sessions."""
    return _studio


def admin():
    return _admin


def absolute(path):
    """``path`` -- a recorded lesson's ``/media/...`` -- as an address a media
    player can open. One already absolute is left as it is."""
    if not path or path.startswith("http://") or path.startswith("https://"):
        return path
    return _base + (path if path.startswith("/") else "/" + path)
