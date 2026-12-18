"""What the app remembers per account that is not a secret."""
from java.com.codename1.io import Preferences

_ONBOARDED = "bastion.onboarded."


def onboarded(user):
    return user is not None and Preferences.get(_ONBOARDED + user, False)


def setOnboarded(user):
    if user is not None:
        Preferences.set(_ONBOARDED + user, True)
