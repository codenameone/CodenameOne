# Python twin of commerce-java-001.
from java.com.codename1.payment import CommerceManager


def snippet():
    # tag::commerce-java-001[]
    if CommerceManager.getInstance().isEntitled("pro"):
        # unlock pro features
        pass
    # end::commerce-java-001[]
