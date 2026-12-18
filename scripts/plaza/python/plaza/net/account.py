"""Keeps what the user chose in Settings with their account.

``prefs`` is still what every screen reads and writes, and still on the
device: that copy is what the app starts from before the server has answered,
and all there is for someone who is signed out. This module is the other half.
When someone signs in it fetches the account's values and puts them into
``prefs``, so a phone they have never used looks like the one they left; and
from then on it is told of every change and sends it back.

A change is not sent the moment it is made. A name typed into a field changes
with every letter, so changes are gathered for a moment and sent as one
request with everything in it.

A change is not forgotten when its request fails, either. The device's values
stay marked as unsent, on the device, until the server has taken them: they
are sent again a little later, and an account load that finds them unsent --
the app restarted before the network came back -- sends them rather than
overwriting them with what the server still holds."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.com.codenameone.examples.plaza.api import PreferencesDto, ProfileDto

from plaza import prefs
from plaza.net import api, session

# How long after the last change the values are sent.
_SETTLE_MILLIS = 700
# How long after a request failed it is sent again.
_RETRY_MILLIS = 30000
# The keys under which each half is marked unsent; the value is the account it
# was not sent for.
_UNSENT_PREFERENCES = "plaza.account.unsent.preferences"
_UNSENT_PROFILE = "plaza.account.unsent.profile"

# True while the account's values are being put into ``prefs``, which reports
# each of them as a change like any other.
_applying = False
_preferencesChanged = False
_profileChanged = False
_waiting = False
# Whether each half of the account's values has arrived since it signed in.
# Until one has, the device's copy of it is not the account's -- it is the
# defaults, or what an earlier session left -- and is not sent.
_preferencesLoaded = False
_profileLoaded = False
# The profile as the server last gave it.
_profile = None
# What a request carries beyond the settings, for a test to look at.
_sent = None
# How many requests of each half were sent. An answer clears the unsent mark
# only if no later request of its half went out after it.
_preferencesSends = 0
_profileSends = 0


def start():
    """Starts listening to ``prefs``. Called once, when the app starts."""
    prefs.onChange(_changed)


def load(done):
    """Fetches the account's settings and profile into ``prefs``, then runs
    ``done`` -- also when the server did not answer, with what the device had.
    Each half is asked for whether or not the other came, and one that did not
    come is asked for again before anything of it is saved."""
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

    # An answer from a session that has since ended still runs ``done``.
    # Signing out and in while the account loads is rare, and the worst of it
    # is the home screen shown a moment before its settings. The data itself
    # is only taken for the account signed in now.
    def thenProfile():
        if _profileLoaded or not _signedInAs(owner):
            done()
            return

        def gotProfile(described):
            global _profile, _profileLoaded, _profileChanged
            if _signedInAs(owner):
                if described is not None and _isUnsent(_UNSENT_PROFILE, owner):
                    # The device has a change the server never took: the
                    # server's name and gender are kept, the rest is the
                    # device's, and is sent.
                    _profile = described
                    _profileLoaded = True
                    _profileChanged = True
                    _schedule(_SETTLE_MILLIS)
                else:
                    _applyProfile(described)
                    _profileLoaded = described is not None
            done()

        api.account().profile(Net.to(gotProfile, lambda status, message: done()))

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


def saveProfile(name, bio, website, done, failed):
    """Saves the name, the line about the user and the link, which only the profile
    screen changes."""
    if not _profileLoaded:
        # The rest of the profile goes out with the name, and it has not been
        # seen yet.
        def fetched():
            if _profileLoaded:
                saveProfile(name, bio, website, done, failed)
            else:
                failed(0, "Could not reach the server. Check your connection.")

        _fetch(fetched)
        return
    wanted = _describedWith(name, bio, website)
    owner = session.owner()

    def saved(user):
        global _profile
        # The answer is about the account that asked.
        if _signedInAs(owner):
            _profile = wanted
            session.setUser(user)
        done()

    api.account().saveProfile(wanted, Net.to(saved, failed))


def lastSent():
    """The preferences sent last, or None when none were."""
    return _sent


def flush():
    """Sends what is waiting now, for a screen that is about to end the session."""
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
    if not _waiting:
        _waiting = True
        CN.setTimeout(millis, lambda: CN.callSerially(_settled))


def _settled():
    global _waiting
    if _waiting:
        _waiting = False
        _send()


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
        # again instead, and the change that brought this about gives way to
        # them. A later change is saved as usual once they are in.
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
        send = _preferencesSends

        def saved(result):
            if send == _preferencesSends:
                _sentFor(_UNSENT_PREFERENCES, owner)

        def failed(status, message):
            global _preferencesChanged
            if _refused(status):
                # Refused: sent again, it would be refused again.
                if send == _preferencesSends:
                    _sentFor(_UNSENT_PREFERENCES, owner)
            elif _signedInAs(owner):
                _preferencesChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().savePreferences(_sent, Net.to(saved, failed))
    if _profileChanged:
        _profileChanged = False
        wanted = _described()
        Preferences.set(_UNSENT_PROFILE, owner)
        _profileSends += 1
        psend = _profileSends

        def savedProfile(user):
            global _profile
            if psend == _profileSends:
                _sentFor(_UNSENT_PROFILE, owner)
            # Signing out sends what is waiting and does not wait for the
            # answer. If somebody else has signed in by the time it comes,
            # this profile is not theirs: kept, its name would go out with
            # their next change and overwrite their own.
            if _signedInAs(owner):
                _profile = wanted

        def failedProfile(status, message):
            global _profileChanged
            if _refused(status):
                if psend == _profileSends:
                    _sentFor(_UNSENT_PROFILE, owner)
            elif _signedInAs(owner):
                _profileChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().saveProfile(wanted, Net.to(savedProfile, failedProfile))


def _refused(status):
    """Whether the server refused a request for what it carried, so that sent
    again it would be refused again. Anything else -- the server not reached
    (0), busy, failing, or the session needing a new token -- may succeed
    later, and the change is kept for then."""
    return 400 <= status < 500 and status != 401 and status != 408 and status != 429


def _isUnsent(key, owner):
    """Whether ``key`` marks a change that ``owner``'s account has not taken."""
    return owner is not None and owner == Preferences.get(key, "")


def _sentFor(key, owner):
    """The server has what ``owner`` left unsent under ``key``. The mark is one
    key for every account, so an answer that comes after somebody else signed
    in leaves theirs alone."""
    if _isUnsent(key, owner):
        Preferences.delete(key)


def _signedInAs(owner):
    """Whether the account signed in now is ``owner``: an answer that comes
    back after the session it was asked in has ended is not acted on."""
    return owner is not None and owner == session.owner()


def _preferences():
    from plaza.ui import lang
    language = prefs.language()
    return PreferencesDto(
        lang.current() if not language else language,
        prefs.theme(),
        prefs.notifyReplies(),
        prefs.notifyReactions(),
        prefs.notifyFollows(),
        prefs.notifyMentions(),
        prefs.privateAccount(),
        prefs.showSensitive())


def _described():
    """The profile to send: the one the server gave, or the name signed in with."""
    if _profile is not None:
        return _profile
    user = session.user()
    return ProfileDto(user.displayName(), user.bio(), user.avatar(), "")


def _describedWith(name, bio, website):
    if _profile is not None:
        avatar = _profile.avatar()
    else:
        user = session.user()
        avatar = "" if user is None else user.avatar()
    return ProfileDto(name, bio, avatar, website)


def _applyPreferences(source):
    global _applying
    if source is None:
        return
    _applying = True
    try:
        # An account that has never chosen a language leaves the device's.
        if source.language():
            prefs.setLanguage(source.language())
        prefs.setTheme(source.theme())
        prefs.setNotifyReplies(source.notifyReplies())
        prefs.setNotifyReactions(source.notifyReactions())
        prefs.setNotifyFollows(source.notifyFollows())
        prefs.setNotifyMentions(source.notifyMentions())
        prefs.setPrivateAccount(source.privateAccount())
        prefs.setShowSensitive(source.showSensitive())
    finally:
        _applying = False


def _applyProfile(source):
    global _profile
    if source is not None:
        _profile = source
