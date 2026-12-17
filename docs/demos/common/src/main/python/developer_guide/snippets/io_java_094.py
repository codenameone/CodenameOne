# Python twin of io-java-094.
from java.com.codename1.io import Preferences


def snippet(myToken):
    # tag::io-java-094[]
    Preferences.set("token", myToken)
    # end::io-java-094[]
