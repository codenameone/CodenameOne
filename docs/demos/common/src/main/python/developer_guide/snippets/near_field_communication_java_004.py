# Python twin of near-field-communication-java-004.
from java.com.codename1.nfc import ApduResponse, HostCardEmulationService, Nfc


# tag::near-field-communication-java-004[]
class MyService(HostCardEmulationService):
    def getAids(self):
        return ["F0010203040506"]

    def processCommand(self, apdu):
        if len(apdu) > 1 and (apdu[1] & 0xFF) == 0xA4:
            # SELECT -- terminal has just routed an APDU to our AID
            return ApduResponse.withStatus(b"OK", ApduResponse.swSuccess())
        return ApduResponse.swInsNotSupported()


def register_service():
    Nfc.getInstance().registerHostCardEmulationService(MyService())
# end::near-field-communication-java-004[]
