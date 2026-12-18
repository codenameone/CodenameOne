# Python twin of appArg.
from java.com.codename1.ui import Display


def read_argument():
    # tag::appArg[]
    arg = Display.getInstance().getProperty("AppArg", None)
    # end::appArg[]
    return arg
