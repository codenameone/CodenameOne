# Python twin of nearby-devices-java-001.
from java.com.codename1.nearby.ranging import (Ranging, RangingAdapter, RangingRole,
                                               RangingToken, RangingUnit)
from java.com.codename1.ui import Component
from java.java.lang import Math


# The compass arrow of the application, which turns to face the other device.
class Arrow(Component):
    def setAngle(self, angle):
        self.angle = angle


# tag::nearby-devices-java-001[]
class _Ranged(RangingAdapter):
    def __init__(self, label, arrow):
        super().__init__()
        self.label = label
        self.arrow = arrow

    def updated(self, u):
        if u.hasDistance():
            self.label.setText(str(Math.round(u.getDistance(RangingUnit.CENTIMETERS))) + " cm")
        if u.hasDirection():
            self.arrow.setAngle(u.getAzimuth())


def start_ranging(characteristic, label, arrow, theirToken):
    if not Ranging.isSupported():
        return  # no ultra-wideband radio on this device

    def on_session(session, err):
        if err is not None:
            return
        # 1. publish our token however the two apps already talk
        characteristic.write(session.getLocalToken().toByteArray())

        # 2. when theirs arrives, start measuring
        session.addRangingListener(_Ranged(label, arrow))
        session.start(RangingToken.fromByteArray(theirToken))

    Ranging.prepareSession(RangingRole.CONTROLLER).onResult(on_session)
# end::nearby-devices-java-001[]
