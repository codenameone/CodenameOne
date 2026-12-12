# Python twin of maxAge (scripts/developer-guide/python_twins.rb).
from java.com.codename1.continuity import Continuity


def snippet():
    # tag::maxAge[]
    def expireACheckout():
        Continuity.setMaxAge(15 * 60 * 1000)
    # end::maxAge[]
