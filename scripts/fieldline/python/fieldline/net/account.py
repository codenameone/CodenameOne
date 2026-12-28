"""Keeps what the user chose in Settings with their account.

``prefs`` is still what every screen reads and writes, and still on the
device: that copy is what the app starts from before the server has answered,
and all there is for someone who is signed out. This module is the other
half. When someone signs in it fetches the account's values and puts them
into ``prefs``, so a phone they have never used looks like the one they left;
and from then on it is told of every change and sends it back.

A change is not sent the moment it is made. A name typed into a field changes
with every letter, so changes are gathered for a moment and sent as one
request with everything in it.

A change is not forgotten when its request fails, either. The device's values
stay marked as unsent, on the device, until the server has taken them: they
are sent again a little later, and an account load that finds them unsent --
the app restarted before the network came back -- sends them rather than
overwriting them with what the server still holds.
"""
from java.com.codename1.appkit import Net
from java.com.codename1.io import Preferences
from java.com.codename1.ui import CN
from java.com.codenameone.examples.fieldline.api import PreferencesDto, ProfileDto

from fieldline import prefs
from fieldline.net import api, session

# How long after the last change the values are sent.
_SETTLE_MILLIS = 700
# How long after a request failed it is sent again.
_RETRY_MILLIS = 30000
# The keys under which each half is marked unsent; the value is the account
# it was not sent for.
_UNSENT_PREFERENCES = "fieldline.account.unsent.preferences"
_UNSENT_PROFILE = "fieldline.account.unsent.profile"


class _State:
    # True while the account's values are being put into prefs, which
    # reports each of them as a change like any other.
    applying = False
    preferencesChanged = False
    profileChanged = False
    waiting = False
    # Whether each half of the account's values has arrived since it signed
    # in. Until one has, the device's copy of it is not the account's -- it is
    # the defaults, or what an earlier session left -- and is not sent.
    preferencesLoaded = False
    profileLoaded = False
    # The profile as the server last gave it: the name and the phone are part
    # of it, and are sent back as they were with the rest.
    profile = None
    # What a request carries beyond the settings, for a test to look at.
    sent = None
    # How many requests of each half were sent. An answer clears the unsent
    # mark only if no later request of its half went out after it.
    preferencesSends = 0
    profileSends = 0


_s = _State()


def start():
    """Starts listening to prefs. Called once, when the app starts."""
    prefs.onChange(_changed)


def load(done):
    """Fetches the account's settings and profile into prefs, then runs
    ``done`` -- also when the server did not answer, with what the device
    had. Each half is asked for whether or not the other came, and one that
    did not come is asked for again before anything of it is saved."""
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

    # An answer from a session that has since ended still runs ``done``.
    # Signing out and in while the account loads is rare, and the worst of it
    # is the home screen shown a moment before its settings, which the new
    # session's own load applies when it ends. The data itself is only taken
    # for the account signed in now, which is checked below.
    def thenProfile():
        if _s.profileLoaded or not _signedInAs(owner):
            done()
            return

        def got(described):
            if not _s.profileLoaded and _signedInAs(owner) and described is not None and described.name() is not None:
                if _isUnsent(_UNSENT_PROFILE, owner):
                    # The device has a change the server never took: the
                    # server's name and phone are kept, the rest is the
                    # device's, and is sent.
                    _s.profile = described
                    _s.profileLoaded = True
                    _s.profileChanged = True
                    _schedule(_SETTLE_MILLIS)
                else:
                    _applyProfile(described)
                    _s.profileLoaded = True
            done()

        api.account().profile(Net.to(got, lambda status, message: done()))

    if _s.preferencesLoaded:
        thenProfile()
        return

    def gotPreferences(preferences):
        # Asked for twice, only the first answer counts: what was chosen since
        # must not go back to what the second says.
        if not _s.preferencesLoaded and _signedInAs(owner) and _isAnswer(preferences):
            if _isUnsent(_UNSENT_PREFERENCES, owner) or _s.preferencesChanged and prefs.isAccountSeen():
                # As for the profile: the device's are newer.
                _s.preferencesLoaded = True
                _s.preferencesChanged = True
                _schedule(_SETTLE_MILLIS)
            else:
                _applyPreferences(preferences)
                _s.preferencesLoaded = True
                prefs.setAccountSeen()
        thenProfile()

    api.account().preferences(Net.to(gotPreferences, lambda status, message: thenProfile()))


def profile():
    """The profile last fetched or saved, or None before there is one."""
    return _s.profile


def saveProfile(name, phone, done, failed):
    """Saves the name and the phone number, which only the profile screen
    changes."""
    if not _s.profileLoaded:
        # The rest of the profile goes out with the name, and it has not been
        # seen yet; see _send().
        def fetched():
            if _s.profileLoaded:
                saveProfile(name, phone, done, failed)
            else:
                failed(0, "Could not reach the server. Check your connection.")
        _fetch(fetched)
        return
    wanted = ProfileDto(name, phone)
    owner = session.owner()

    def saved(user):
        # The answer is about the account that asked; see _send().
        if _signedInAs(owner):
            if not session.isSomebody(user):
                failed(0, "Could not reach the server. Check your connection.")
                return
            _s.profile = wanted
            session.setUser(user)
        done()

    api.account().saveProfile(wanted, Net.to(saved, failed))


def lastSent():
    """The preferences sent last, or None when none were."""
    return _s.sent


def flush():
    """Sends what is waiting now, for a screen that is about to end the
    session."""
    _s.waiting = False
    _send()


def _changed(name):
    # The calendar events are this device's own, not the account's.
    if _s.applying or session.user() is None or name == prefs.CALENDAR_EVENTS:
        return
    _s.preferencesChanged = True
    _schedule(_SETTLE_MILLIS)


def _schedule(millis):
    # Sends what has changed ``millis`` from now, unless a send is already
    # waiting.
    if not _s.waiting:
        _s.waiting = True

        def due():
            if _s.waiting:
                _s.waiting = False
                _send()

        CN.setTimeout(millis, lambda: CN.callSerially(due))


def _send():
    if session.user() is None:
        _s.preferencesChanged = False
        _s.profileChanged = False
        return
    if (_s.preferencesChanged and not _s.preferencesLoaded) or (_s.profileChanged and not _s.profileLoaded):
        # The account's values never arrived, so what the device holds in
        # their place is not known to be this account's: sent, it would
        # replace on the server what was never seen here. They are asked for
        # again instead, and the change that brought this about gives way to
        # them. A later change is saved as usual once they are in. Only where
        # an earlier session brought them are the device's known to be the
        # newer.
        asked = session.owner()
        kept = _s.preferencesChanged and not _s.preferencesLoaded and prefs.isAccountSeen()
        if kept:
            Preferences.set(_UNSENT_PREFERENCES, asked)
        _s.preferencesChanged = _s.preferencesChanged and _s.preferencesLoaded
        _s.profileChanged = _s.profileChanged and _s.profileLoaded

        def fetched():
            if kept and not _s.preferencesLoaded and _signedInAs(asked):
                _s.preferencesChanged = True
                _schedule(_RETRY_MILLIS)

        _fetch(fetched)
    owner = session.owner()
    if _s.preferencesChanged:
        _s.preferencesChanged = False
        _s.sent = _preferences()
        # Marked before it goes, and cleared once the server has it: until
        # then the device's values are the account's newest.
        Preferences.set(_UNSENT_PREFERENCES, owner)
        _s.preferencesSends += 1
        send = _s.preferencesSends

        def prefsSaved(saved):
            if not _isAnswer(saved):
                prefsFailed(0, "")
            elif send == _s.preferencesSends:
                _sentFor(_UNSENT_PREFERENCES, owner)

        def prefsFailed(status, message):
            if _refused(status):
                # Refused: sent again, it would be refused again.
                if send == _s.preferencesSends:
                    _sentFor(_UNSENT_PREFERENCES, owner)
            elif _signedInAs(owner):
                _s.preferencesChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().savePreferences(_s.sent, Net.to(prefsSaved, prefsFailed))
    if _s.profileChanged:
        _s.profileChanged = False
        wanted = _described()
        Preferences.set(_UNSENT_PROFILE, owner)
        _s.profileSends += 1
        psend = _s.profileSends

        def profileSaved(user):
            if not session.isSomebody(user):
                profileFailed(0, "")
                return
            if psend == _s.profileSends:
                _sentFor(_UNSENT_PROFILE, owner)
            # Signing out sends what is waiting and does not wait for the
            # answer. If somebody else has signed in by the time it comes,
            # this profile is not theirs: kept, its name and phone would go
            # out with their next change and overwrite their own.
            if _signedInAs(owner):
                _s.profile = wanted

        def profileFailed(status, message):
            if _refused(status):
                if psend == _s.profileSends:
                    _sentFor(_UNSENT_PROFILE, owner)
            elif _signedInAs(owner):
                _s.profileChanged = True
                _schedule(_RETRY_MILLIS)

        api.account().saveProfile(wanted, Net.to(profileSaved, profileFailed))


def _isAnswer(described):
    # Whether these are an account's. The page of a network that wants a
    # password first reads as an answer with nothing in it.
    return described is not None and described.theme() is not None


def forget(owner):
    """The account ``owner`` was closed: nothing of it is sent any more."""
    _sentFor(_UNSENT_PREFERENCES, owner)
    _sentFor(_UNSENT_PROFILE, owner)
    if _signedInAs(owner):
        _s.preferencesChanged = False
        _s.profileChanged = False


def _refused(status):
    # Whether the server refused a request for what it carried, so that sent
    # again it would be refused again. Anything else -- the server not reached
    # (0), busy, failing, or the session needing a new token -- may succeed
    # later, and the change is kept for then.
    return 400 <= status < 500 and status != 401 and status != 408 and status != 429


def _isUnsent(key, owner):
    # Whether ``key`` marks a change that ``owner``'s account has not taken.
    return owner is not None and owner == Preferences.get(key, "")


def _sentFor(key, owner):
    # The server has what ``owner`` left unsent under ``key``. The mark is one
    # key for every account, so an answer that comes after somebody else
    # signed in leaves theirs alone: it may be a change of their own that
    # never went through, and cleared it would be lost to the server's copy.
    if _isUnsent(key, owner):
        Preferences.delete(key)


def _signedInAs(owner):
    # Whether the account signed in now is ``owner`` (session.owner()): an
    # answer that comes back after the session it was asked in has ended is
    # not acted on.
    return owner is not None and owner == session.owner()


def _preferences():
    from fieldline.ui import lang
    language = prefs.language()
    return PreferencesDto(lang.current() if not language else language,
                          prefs.theme(),
                          prefs.notifyAssignments(),
                          prefs.notifyScheduleChanges(),
                          prefs.calendarSync(),
                          prefs.aiAssist())


def _described():
    # The profile to send: the one the server gave, or the session's.
    p = _s.profile
    name = session.user().displayName() if p is None else p.name()
    return ProfileDto(name, session.user().phone() if p is None else p.phone())


def _applyPreferences(source):
    if source is None:
        return
    _s.applying = True
    try:
        # An account that has never chosen a language leaves the device's.
        if source.language():
            prefs.setLanguage(source.language())
        prefs.setTheme(source.theme())
        prefs.setNotifyAssignments(source.notifyAssignments())
        prefs.setNotifyScheduleChanges(source.notifyScheduleChanges())
        prefs.setCalendarSync(source.calendarSync())
        prefs.setAiAssist(source.aiAssist())
    finally:
        _s.applying = False


def _applyProfile(source):
    if source is not None:
        _s.profile = source
