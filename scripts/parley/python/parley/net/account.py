"""Keeps what the person chose in Settings with their account.

``prefs`` is still what every screen reads and writes, and still on the
device: that copy is what the app starts from before the server has answered,
and all there is for someone who is signed out. This module is the other half.
When someone signs in it fetches the account's values and puts them into
``prefs``, so a phone they have never used looks like the one they left; and
from then on it is told of every change and sends it back.

A change is not sent the moment it is made: a name typed into a field changes
with every letter, so changes are gathered for a moment and sent as one
request. A change is not forgotten when its request fails, either: the
device's values stay marked as unsent, on the device, until the server has
taken them, and are sent again a little later."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.com.codenameone.examples.parley.api import PreferencesDto, ProfileDto

from parley import prefs
from parley.net import api, session

# How long after the last change the values are sent.
_SETTLE_MILLIS = 700
# How long after a request failed it is sent again.
_RETRY_MILLIS = 30000
# The keys under which each half is marked unsent; the value is the account it
# was not sent for.
_UNSENT_PREFERENCES = "parley.account.unsent.preferences"
_UNSENT_PROFILE = "parley.account.unsent.profile"


class _State:
    # True while the account's values are being put into ``prefs``, which
    # reports each of them as a change like any other.
    applying = False
    preferencesChanged = False
    profileChanged = False
    waiting = False
    # Whether each half has arrived since the person signed in. Until it has,
    # the device's copy is not the account's and is not sent.
    preferencesLoaded = False
    profileLoaded = False
    profile = None
    sent = None
    # An answer clears the unsent mark only if no later request of its half
    # went out after it.
    preferencesSends = 0
    profileSends = 0


_s = _State()


def start():
    """Starts listening to ``prefs``. Called once, when the app starts."""
    prefs.onChange(_changed)


def load(done):
    """Fetches the account's preferences and profile and applies them."""
    if session.user() is None:
        done()
        return
    _s.profile = None
    _s.preferencesLoaded = False
    _s.profileLoaded = False
    # What another account left unsent is not this one's to send.
    owner = session.owner()
    if not _isUnsent(_UNSENT_PREFERENCES, owner):
        Preferences.delete(_UNSENT_PREFERENCES)
    if not _isUnsent(_UNSENT_PROFILE, owner):
        Preferences.delete(_UNSENT_PROFILE)
    _fetch(done)


def _fetch(done):
    owner = session.owner()

    def thenProfile():
        # An answer from a session that has since ended still runs ``done``:
        # the data itself is only taken for the account signed in now.
        if _s.profileLoaded or not _signedInAs(owner):
            done()
            return

        def gotProfile(described):
            if _signedInAs(owner):
                if described is not None and _isUnsent(_UNSENT_PROFILE, owner):
                    # The device has a change the server never took: the
                    # server's name and about are kept, the rest is the
                    # device's, and is sent.
                    _s.profile = described
                    _s.profileLoaded = True
                    _s.profileChanged = True
                    _schedule(_SETTLE_MILLIS)
                else:
                    _applyProfile(described)
                    _s.profileLoaded = described is not None
            done()

        api.account().profile(Net.to(gotProfile, lambda status, message: done()))

    if _s.preferencesLoaded:
        thenProfile()
        return

    def gotPreferences(preferences):
        if _signedInAs(owner):
            if preferences is not None and _isUnsent(_UNSENT_PREFERENCES, owner):
                # As for the profile: the device's are newer.
                _s.preferencesLoaded = True
                _s.preferencesChanged = True
                _schedule(_SETTLE_MILLIS)
            else:
                _applyPreferences(preferences)
                _s.preferencesLoaded = preferences is not None
        thenProfile()

    api.account().preferences(Net.to(gotPreferences, lambda status, message: thenProfile()))


def profile():
    """The profile as the server last gave it, or None."""
    return _s.profile


def saveProfile(name, about, done, failed):
    if not _s.profileLoaded:
        # The rest of the profile goes out with the name, and it has not
        # been seen yet; see _send.
        def fetched():
            if _s.profileLoaded:
                saveProfile(name, about, done, failed)
            else:
                failed(0, "Could not reach the server. Check your connection.")

        _fetch(fetched)
        return
    wanted = ProfileDto(name, about)
    owner = session.owner()

    def saved(user):
        # The answer is about the account that asked; see _send.
        if _signedInAs(owner):
            _s.profile = wanted
            session.setUser(user)
        done()

    api.account().saveProfile(wanted, Net.to(saved, failed))


def lastSent():
    """What the last request carried, for a test to look at."""
    return _s.sent


def flush():
    """Sends what is waiting at once (signing out does)."""
    _s.waiting = False
    _send()


def _changed(name):
    if _s.applying or session.user() is None:
        return
    _s.preferencesChanged = True
    _schedule(_SETTLE_MILLIS)


def _schedule(millis):
    if not _s.waiting:
        _s.waiting = True
        CN.setTimeout(millis, lambda: CN.callSerially(_settled))


def _settled():
    if _s.waiting:
        _s.waiting = False
        _send()


def _send():
    if session.user() is None:
        _s.preferencesChanged = False
        _s.profileChanged = False
        return
    if (_s.preferencesChanged and not _s.preferencesLoaded) or (_s.profileChanged and not _s.profileLoaded):
        # The account's values never arrived, so what the device holds in
        # their place is not known to be this account's: sent, it would
        # replace on the server what was never seen here. They are asked
        # for again instead, and the change that brought this about gives
        # way to them. A later change is saved as usual once they are in.
        _s.preferencesChanged = _s.preferencesChanged and _s.preferencesLoaded
        _s.profileChanged = _s.profileChanged and _s.profileLoaded
        _fetch(lambda: None)
    owner = session.owner()
    if _s.preferencesChanged:
        _s.preferencesChanged = False
        _s.sent = _preferences()
        # Marked before it goes, and cleared once the server has it: until
        # then the device's values are the account's newest.
        Preferences.set(_UNSENT_PREFERENCES, owner)
        _s.preferencesSends += 1
        number = _s.preferencesSends

        def saved(result):
            if number == _s.preferencesSends:
                _sentFor(_UNSENT_PREFERENCES, owner)

        def failed(status, message):
            if _refused(status):
                # Refused: sent again, it would be refused again.
                if number == _s.preferencesSends:
                    _sentFor(_UNSENT_PREFERENCES, owner)
            elif _signedInAs(owner):
                _s.preferencesChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().savePreferences(_s.sent, Net.to(saved, failed))
    if _s.profileChanged:
        _s.profileChanged = False
        wanted = _described()
        Preferences.set(_UNSENT_PROFILE, owner)
        _s.profileSends += 1
        sending = _s.profileSends

        def savedProfile(user):
            if sending == _s.profileSends:
                _sentFor(_UNSENT_PROFILE, owner)
            # Signing out sends what is waiting and does not wait for the
            # answer. If somebody else has signed in by the time it comes,
            # this profile is not theirs: kept, its name would go out with
            # their next change and overwrite their own.
            if _signedInAs(owner):
                _s.profile = wanted

        def failedProfile(status, message):
            if _refused(status):
                if sending == _s.profileSends:
                    _sentFor(_UNSENT_PROFILE, owner)
            elif _signedInAs(owner):
                _s.profileChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().saveProfile(wanted, Net.to(savedProfile, failedProfile))


def _refused(status):
    return 400 <= status < 500 and status != 401 and status != 408 and status != 429


def _isUnsent(key, owner):
    return owner is not None and owner == Preferences.get(key, "")


def _sentFor(key, owner):
    if _isUnsent(key, owner):
        Preferences.delete(key)


def _signedInAs(owner):
    return owner is not None and owner == session.owner()


def _preferences():
    from parley.ui import lang
    language = prefs.language()
    return PreferencesDto(
        lang.current() if len(language) == 0 else language,
        prefs.theme(),
        prefs.notifyMessages(),
        prefs.notifyGroups(),
        prefs.notifyCalls(),
        prefs.readReceipts(),
        prefs.typingIndicators(),
        prefs.lastSeen(),
        prefs.profilePhoto(),
        prefs.disappearingSeconds(),
        prefs.screenSecurity(),
        prefs.appLock())


def _described():
    if _s.profile is not None:
        return _s.profile
    user = session.user()
    return ProfileDto(user.displayName(), user.about())


def _applyPreferences(source):
    if source is None:
        return
    _s.applying = True
    try:
        # An account that has never chosen a language leaves the device's.
        if source.language() is not None and len(source.language()) > 0:
            prefs.setLanguage(source.language())
        prefs.setTheme(source.theme())
        prefs.setNotifyMessages(source.notifyMessages())
        prefs.setNotifyGroups(source.notifyGroups())
        prefs.setNotifyCalls(source.notifyCalls())
        prefs.setReadReceipts(source.readReceipts())
        prefs.setTypingIndicators(source.typingIndicators())
        if source.lastSeen() is not None and len(source.lastSeen()) > 0:
            prefs.setLastSeen(source.lastSeen())
        if source.profilePhoto() is not None and len(source.profilePhoto()) > 0:
            prefs.setProfilePhoto(source.profilePhoto())
        prefs.setDisappearingSeconds(source.disappearingSeconds())
        prefs.setScreenSecurity(source.screenSecurity())
        prefs.setAppLock(source.appLock())
        _s.sent = source
    finally:
        _s.applying = False


def _applyProfile(source):
    if source is not None:
        _s.profile = source
