# Python twin of maxAge (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.continuity import Continuity


def snippet():
    # tag::maxAge[]
    def expireACheckout():
        Continuity.setMaxAge(15 * 60 * 1000)
    # end::maxAge[]
