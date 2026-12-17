# Python twin of commerce-simulator.
from java.com.codename1.ui import CN, Display


def snippet():
    # tag::commerce-simulator[]
    # In init(), before the first CommerceManager call, and only in the
    # simulator: a device build carries its own build key.
    if CN.isSimulator():
        Display.getInstance().setProperty("build_key", "the-build-key-of-your-account")
    # end::commerce-simulator[]
