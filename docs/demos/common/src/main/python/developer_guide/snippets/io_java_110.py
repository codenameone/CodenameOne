# Python twin of io-java-110.
from java.com.codename1.io.gzip import GZConnectionRequest


def snippet():
    # tag::io-java-110[]
    con = GZConnectionRequest()
    con.addRequestHeader("Accept-Encoding", "gzip")
    # end::io-java-110[]
