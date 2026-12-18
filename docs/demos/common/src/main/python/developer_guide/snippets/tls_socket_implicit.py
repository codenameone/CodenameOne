# Python twin of tls-socket-implicit.
from java.com.codename1.io import Socket


def snippet():
    # tag::tls-socket-implicit[]
    imap = Socket.open("imap.example.com", 993, 10000, True)
    # end::tls-socket-implicit[]
