# Python twin of events-java-009.
from java.com.codename1.ui import Toolbar
from java.com.codename1.ui.events import ScrollListener


# tag::events-java-009[]
class CustomToolbar(Toolbar, ScrollListener):
    def __init__(self):
        super().__init__()
        self.alpha = 0

    def paintComponentBackground(self, g):
        a = g.getAlpha()
        g.setAlpha(self.alpha)
        super().paintComponentBackground(g)
        g.setAlpha(a)

    def scrollChanged(self, scrollX, scrollY, oldscrollX, oldscrollY):
        alpha = scrollY
        alpha = max(alpha, 0)
        alpha = min(alpha, 255)
        self.alpha = alpha
# end::events-java-009[]
