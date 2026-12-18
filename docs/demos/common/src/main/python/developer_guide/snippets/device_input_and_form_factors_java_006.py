# Python twin of device-input-and-form-factors-java-006.
from java.com.codename1.ui import CN, Form


# tag::device-input-and-form-factors-java-006[]
class FoldAwareForm(Form):
    def __init__(self):
        super().__init__()
        self.posture_listener = None

    def relayoutForPosture(self, posture):
        self.revalidate()

    def initComponent(self):
        super().initComponent()
        self.posture_listener = lambda e: self.relayoutForPosture(CN.getDevicePosture())
        CN.addPostureListener(self.posture_listener)

    def deinitialize(self):
        # CN registers on the singleton Display, so a screen that never
        # unregisters stays reachable and keeps receiving posture changes
        CN.removePostureListener(self.posture_listener)
        super().deinitialize()
# end::device-input-and-form-factors-java-006[]
