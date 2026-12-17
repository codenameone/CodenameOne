# Python twin of security-java-032 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import SecureStorage


def snippet(token):
    # tag::security-java-032[]
    ss = SecureStorage.getInstance()
    ss.set("auth.token", token)
    token = ss.get("auth.token")   # null if absent
    ss.remove("auth.token")
    # end::security-java-032[]
