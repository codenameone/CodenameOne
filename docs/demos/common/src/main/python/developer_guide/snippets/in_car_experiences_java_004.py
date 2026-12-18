# Python twin of in-car-experiences-java-004.
from java.com.codename1.car import Car, CarConnectionListener
from java.com.codename1.ui import Form


class _Listener(CarConnectionListener):
    def __init__(self, owner):
        super().__init__()
        self.owner = owner

    def carConnected(self, ctx):
        self.owner.startLocationStream()

    def carDisconnected(self):
        self.owner.stopLocationStream()


def snippet():
    # tag::in-car-experiences-java-004[]
    class CarAwareForm(Form):
        # Car keeps the listener in a static list, so a screen-scoped observer
        # has to hand back this exact instance or every recreated screen stays
        # reachable and keeps receiving connection callbacks
        def __init__(self):
            super().__init__()
            self.connectionListener = None

        def initComponent(self):
            super().initComponent()
            self.connectionListener = _Listener(self)
            Car.addConnectionListener(self.connectionListener)

        def deinitialize(self):
            Car.removeConnectionListener(self.connectionListener)
            super().deinitialize()

        def startLocationStream(self):
            pass

        def stopLocationStream(self):
            pass

    # end::in-car-experiences-java-004[]
    return CarAwareForm
