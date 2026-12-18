# Python twin of nearby-devices-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.nearby.ranging import Ranging, RangingRole


def snippet(characteristic, listener, configurationFromTheAccessory):
    # tag::nearby-devices-java-002[]
    def on_session(session, err):
        if err is not None:
            return
        session.addRangingListener(listener)

        def on_shareable(shareable, failure):
            if failure is None:
                characteristic.write(shareable)  # forward it back

        session.startAccessory(configurationFromTheAccessory).onResult(on_shareable)

    Ranging.prepareSession(RangingRole.CONTROLLER).onResult(on_session)
    # end::nearby-devices-java-002[]
