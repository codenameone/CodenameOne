# Python twin of lowLevelAnimate.
from java.com.codename1.ui import Component


class StatusSpinner(Component):
    def __init__(self):
        super().__init__()
        self.spinValue = 0
        self.userStatusPending = False

    # tag::lowLevelAnimate[]
    def animate(self):
        if self.userStatusPending:
            self.spinValue += 1
            super().animate()
            return True
        return super().animate()
    # end::lowLevelAnimate[]
