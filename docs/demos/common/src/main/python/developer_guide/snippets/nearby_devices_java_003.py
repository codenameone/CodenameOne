# Python twin of nearby-devices-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.nearby.ranging import RangingToken


def snippet(session, address, channel, preambleIndex, sessionId, sessionKey):
    # tag::nearby-devices-java-003[]
    tag = RangingToken.forUwbAddress(address, channel, preambleIndex, sessionId, sessionKey)
    session.start(tag)
    # end::nearby-devices-java-003[]
