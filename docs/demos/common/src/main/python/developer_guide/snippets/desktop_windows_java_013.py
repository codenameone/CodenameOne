# Python twin of desktop-windows-java-013 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import LayeredLayout


# The marker class the overlay layer is keyed by, as in the Java snippet.
class MyOverlay:
    pass


def snippet(w, buildOverlayContent):
    # tag::desktop-windows-java-013[]
    overlay = w.getFormLayeredPane(MyOverlay, True)
    overlay.setLayout(LayeredLayout())
    overlay.add(buildOverlayContent())
    w.revalidate()
    # end::desktop-windows-java-013[]
