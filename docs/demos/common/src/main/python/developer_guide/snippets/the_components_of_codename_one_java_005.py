# Python twin of the-components-of-codename-one-java-005.
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-005[]
    drawer = Container(BoxLayout.y())
    drawer.setSafeAreaRoot(True)  # Ensure safe margins apply before the drawer is visible
    drawer.setSafeArea(True)
    # end::the-components-of-codename-one-java-005[]
