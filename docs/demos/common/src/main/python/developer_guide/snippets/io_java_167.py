# Python twin of io-java-167.
from java.com.codename1.properties import PreferencesObject


def snippet(settingsInstance):
    # tag::io-java-167[]
    PreferencesObject.create(settingsInstance).bind()
    # end::io-java-167[]
