# Python twin of io-java-007.
from java.com.codename1.io import Preferences


def snippet():
    # tag::io-java-007[]
    token = Preferences.get("token", None)
    # end::io-java-007[]
