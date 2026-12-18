# Python twin of the-components-of-codename-one-java-004.
from java.com.codename1.ui import Display


def snippet():
    # tag::the-components-of-codename-one-java-004[]
    form = Display.getInstance().getCurrent()
    safe = form.getSafeArea()

    g = None  # e.g. inside paint()
    g.setClip(safe.getX(), safe.getY(), safe.getWidth(), safe.getHeight())
    # Custom drawing code that should avoid the notch/gesture areas
    # end::the-components-of-codename-one-java-004[]
