# Python twin of nearby-devices-java-005.
from java.com.codename1.nearby.transport import (NearbyTransport, Payload, TransportAdapter,
                                                 TransportStrategy)


# tag::nearby-devices-java-005[]
class _Chat(TransportAdapter):
    def __init__(self, data, process):
        super().__init__()
        self.data = data
        self.process = process

    def endpointFound(self, e):
        NearbyTransport.requestConnection(e, "Shai's phone")

    def connectionRequested(self, r):
        # show r.getAuthenticationToken() on both screens first
        r.accept()

    def connected(self, e):
        NearbyTransport.send(e, Payload.fromBytes(self.data))

    def payloadReceived(self, e, p):
        self.process(p.getBytes())


def start_chat(data, process):
    NearbyTransport.addTransportListener(_Chat(data, process))
    NearbyTransport.startAdvertising("chat", "Shai's phone", TransportStrategy.CLUSTER)
    NearbyTransport.startDiscovery("chat", TransportStrategy.CLUSTER)
# end::nearby-devices-java-005[]
