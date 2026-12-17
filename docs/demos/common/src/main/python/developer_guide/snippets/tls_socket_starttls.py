# Python twin of tls-socket-starttls.
from java.com.codename1.io import Socket


def snippet():
    # tag::tls-socket-starttls[]
    # Blocking: run this on a background thread, never the EDT
    c = Socket.open("smtp.example.com", 587, 10000, False)
    c.setReadTimeout(30000)
    # ... read the greeting, send EHLO and STARTTLS, read the 220 reply
    # exactly up to its line end, then:
    c.startTls("smtp.example.com")  # verifies the certificate and host
    # ... everything from here on is encrypted
    # end::tls-socket-starttls[]
