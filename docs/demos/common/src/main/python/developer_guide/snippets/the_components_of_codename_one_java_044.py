# Python twin of the-components-of-codename-one-java-044.
from java.com.codename1.components import InfiniteProgress


def snippet():
    # tag::the-components-of-codename-one-java-044[]
    ip = InfiniteProgress().showInifiniteBlocking()

    # do some long operation here using invokeAndBlock or do something in a separate thread and callback later
    # when you are done just call

    ip.dispose()
    # end::the-components-of-codename-one-java-044[]
