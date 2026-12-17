# Python twin of embedded-linux-outbox (Embedded-Linux.asciidoc).
from java.com.codename1.io.outbox import Outbox


def snippet(session, deviceId, reading, body, postToServer):
    # tag::embedded-linux-outbox[]
    outbox = Outbox.open(session, "readings@" + deviceId)

    session.beginTransaction()
    session.persist(reading)
    outbox.enqueue("/v1/readings", body)
    session.commitTransaction()

    # From a timer, or when the network comes back:
    def on_message(message):
        status = postToServer(message.getTopic(), message.getKey(), message.getPayload())
        if status < 300:
            return Outbox.DELIVERED
        return Outbox.REJECTED if status < 500 else Outbox.RETRY

    outbox.flush(on_message)
    # end::embedded-linux-outbox[]
