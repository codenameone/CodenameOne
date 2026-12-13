# Python twin of performance-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log


def snippet():
    # tag::performance-java-006[]
    Log.bindCrashProtection(True)
    # end::performance-java-006[]
