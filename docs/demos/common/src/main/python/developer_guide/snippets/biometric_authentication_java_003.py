# Python twin of biometric-authentication-java-003.
from java.com.codename1.security import SecureStorage


def snippet():
    # tag::biometric-authentication-java-003[]
    SecureStorage.getInstance().setKeychainAccessGroup("TEAMID123.group.com.example.app")
    # end::biometric-authentication-java-003[]
