"""Keeps what the user chose in Settings with their account.

``prefs`` is still what every screen reads and writes, and still on the
device: that copy is what the app starts from before the server has
answered, and all there is for someone who is signed out. This module is the
other half. When someone signs in it fetches the account's values and puts
them into ``prefs``, so a phone they have never used looks like the one they
left; and from then on it is told of every change and sends it back.

A change is not sent the moment it is made: changes are gathered for a moment
and sent as one request with everything in it.

A change is not forgotten when its request fails, either. The device's values
stay marked as unsent, on the device, until the server has taken them: they
are sent again a little later, and an account load that finds them unsent --
the app restarted before the network came back -- sends them rather than
overwriting them with what the server still holds.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.com.codenameone.examples.lingo.api import PreferencesDto, ProfileDto

from lingo import prefs
from lingo.net import api, session

# How long after the last change the values are sent.
_SETTLE_MILLIS = 700
# How long after a request failed it is sent again.
_RETRY_MILLIS = 30000
# The keys under which each half is marked unsent; the value is the account
# it was not sent for.
_UNSENT_PREFERENCES = "lingo.account.unsent.preferences"
_UNSENT_PROFILE = "lingo.account.unsent.profile"

# True while the account's values are being put into prefs, which reports
# each of them as a change like any other.
_applying = False
_preferencesChanged = False
_profileChanged = False
_waiting = False
# Whether each half of the account's values has arrived since it signed in.
# Until one has, the device's copy of it is not the account's and is not sent.
_preferencesLoaded = False
_profileLoaded = False
# The profile as the server last gave it: the name and the phone are part of
# it, and are sent back as they were with the rest.
_profile = None
# What a request carries beyond the settings, for a test to look at.
_sent = None
# How many requests of each half were sent. An answer clears the unsent mark
# only if no later request of its half went out after it.
_preferencesSends = 0
_profileSends = 0


def start():
    """Starts listening to prefs. Called once, when the app starts."""
    prefs.onChange(_changed)


def load(done):
    """Fetches the account's settings and profile into prefs, then runs
    ``done`` -- also when the server did not answer, with what the device
    had."""
    global _profile, _preferencesLoaded, _profileLoaded
    if session.user() is None:
        done()
        return
    _profile = None
    _preferencesLoaded = False
    _profileLoaded = False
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
        if _profileLoaded or not _signedInAs(owner):
            done()
            return

        def got(described):
            global _profile, _profileLoaded, _profileChanged
            if _signedInAs(owner):
                if described is not None and _isUnsent(_UNSENT_PROFILE, owner):
                    # The device has a change the server never took: the
                    # server's name and phone are kept, the rest is the
                    # device's, and is sent.
                    _profile = described
                    _profileLoaded = True
                    _profileChanged = True
                    _schedule(_SETTLE_MILLIS)
                else:
                    _applyProfile(described)
                    _profileLoaded = described is not None
            done()

        api.account().profile(Net.to(got, lambda status, message: done()))

    if _preferencesLoaded:
        thenProfile()
        return

    def gotPreferences(preferences):
        global _preferencesLoaded, _preferencesChanged
        if _signedInAs(owner):
            if preferences is not None and _isUnsent(_UNSENT_PREFERENCES, owner):
                # As for the profile: the device's are newer.
                _preferencesLoaded = True
                _preferencesChanged = True
                _schedule(_SETTLE_MILLIS)
            else:
                _applyPreferences(preferences)
                _preferencesLoaded = preferences is not None
        thenProfile()

    api.account().preferences(Net.to(gotPreferences, lambda status, message: thenProfile()))


def profile():
    """The profile last fetched or saved, or None before there is one."""
    return _profile


def saveProfile(name, phone, done, failed):
    """Saves the name and the phone number, which only the profile screen
    changes."""
    if not _profileLoaded:
        # The rest of the profile goes out with the name, and it has not been
        # seen yet; see _send().
        def fetched():
            if _profileLoaded:
                saveProfile(name, phone, done, failed)
            else:
                failed(0, "Could not reach the server. Check your connection.")

        _fetch(fetched)
        return
    wanted = ProfileDto(name, phone)
    owner = session.owner()

    def saved(user):
        global _profile
        # The answer is about the account that asked; see _send().
        if _signedInAs(owner):
            _profile = wanted
            session.setUser(user)
        done()

    api.account().saveProfile(wanted, Net.to(saved, failed))


def lastSent():
    """The preferences sent last, or None when none were."""
    return _sent


def flush():
    """Sends what is waiting now, for a screen that is about to end the
    session."""
    global _waiting
    _waiting = False
    _send()


def _changed(name):
    global _preferencesChanged
    if _applying or session.user() is None:
        return
    _preferencesChanged = True
    _schedule(_SETTLE_MILLIS)


def _schedule(millis):
    """Sends what has changed ``millis`` from now, unless a send is already
    waiting."""
    global _waiting
    if _waiting:
        return
    _waiting = True

    def fire():
        global _waiting
        if _waiting:
            _waiting = False
            _send()

    CN.setTimeout(millis, lambda: CN.callSerially(fire))


def _send():
    global _preferencesChanged, _profileChanged, _sent, _preferencesSends, _profileSends
    if session.user() is None:
        _preferencesChanged = False
        _profileChanged = False
        return
    if (_preferencesChanged and not _preferencesLoaded) or (_profileChanged and not _profileLoaded):
        # The account's values never arrived, so what the device holds in
        # their place is not known to be this account's: sent, it would
        # replace on the server what was never seen here. They are asked for
        # again instead, and the change that brought this about gives way.
        _preferencesChanged = _preferencesChanged and _preferencesLoaded
        _profileChanged = _profileChanged and _profileLoaded
        _fetch(lambda: None)
    owner = session.owner()
    if _preferencesChanged:
        _preferencesChanged = False
        _sent = _preferences()
        # Marked before it goes, and cleared once the server has it: until
        # then the device's values are the account's newest.
        Preferences.set(_UNSENT_PREFERENCES, owner)
        _preferencesSends += 1
        sendNo = _preferencesSends

        def prefsFailed(status, message):
            global _preferencesChanged
            if _refused(status):
                # Refused: sent again, it would be refused again.
                if sendNo == _preferencesSends:
                    _sentFor(_UNSENT_PREFERENCES, owner)
            elif _signedInAs(owner):
                _preferencesChanged = True
                _schedule(_RETRY_MILLIS)

        def prefsSaved(saved):
            if sendNo == _preferencesSends:
                _sentFor(_UNSENT_PREFERENCES, owner)

        api.account().savePreferences(_sent, Net.to(prefsSaved, prefsFailed))
    if _profileChanged:
        _profileChanged = False
        wanted = _described()
        Preferences.set(_UNSENT_PROFILE, owner)
        _profileSends += 1
        profileNo = _profileSends

        def profileSaved(user):
            global _profile
            if profileNo == _profileSends:
                _sentFor(_UNSENT_PROFILE, owner)
            # Signing out sends what is waiting and does not wait for the
            # answer. If somebody else has signed in by the time it comes,
            # this profile is not theirs.
            if _signedInAs(owner):
                _profile = wanted

        def profileFailed(status, message):
            global _profileChanged
            if _refused(status):
                if profileNo == _profileSends:
                    _sentFor(_UNSENT_PROFILE, owner)
            elif _signedInAs(owner):
                _profileChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().saveProfile(wanted, Net.to(profileSaved, profileFailed))


def _refused(status):
    """Whether the server refused a request for what it carried, so that sent
    again it would be refused again. Anything else may succeed later."""
    return 400 <= status < 500 and status not in (401, 408, 429)


def _isUnsent(key, owner):
    """Whether ``key`` marks a change that ``owner``'s account has not taken."""
    return owner is not None and owner == Preferences.get(key, "")


def _sentFor(key, owner):
    """The server has what ``owner`` left unsent under ``key``. An answer that
    comes after somebody else signed in leaves theirs alone."""
    if _isUnsent(key, owner):
        Preferences.delete(key)


def _signedInAs(owner):
    """Whether the account signed in now is ``owner``: an answer that comes
    back after the session it was asked in has ended is not acted on."""
    return owner is not None and owner == session.owner()


def _preferences():
    from lingo.ui import lang
    language = prefs.language()
    return PreferencesDto(language if language else lang.current(),
                          prefs.theme(),
                          prefs.notifyReminders(),
                          prefs.notifyLive(),
                          prefs.wifiOnlyModel(),
                          prefs.cloudTutor())


def _described():
    """The profile to send: the one the server gave, or the session's."""
    name = session.user().displayName() if _profile is None else _profile.name()
    phone = session.user().phone() if _profile is None else _profile.phone()
    return ProfileDto(name, phone)


def _applyPreferences(src):
    global _applying
    if src is None:
        return
    _applying = True
    try:
        # An account that has never chosen a language leaves the device's.
        if src.language():
            prefs.setLanguage(src.language())
        prefs.setTheme(src.theme())
        prefs.setNotifyReminders(src.notifyReminders())
        prefs.setNotifyLive(src.notifyLive())
        prefs.setWifiOnlyModel(src.wifiOnlyModel())
        prefs.setCloudTutor(src.cloudTutor())
    finally:
        _applying = False


def _applyProfile(src):
    global _profile
    if src is not None:
        _profile = src
