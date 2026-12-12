# Python twin of embedded-linux-mtls (Embedded-Linux.asciidoc).
from java.com.codename1.io import ConnectionRequest


def snippet(fleetUrl, certificatePem, keys):
    # tag::embedded-linux-mtls[]
    request = ConnectionRequest(fleetUrl + "/v1/readings", True)
    request.setClientCertificate(certificatePem, keys.getPrivateKey())
    # end::embedded-linux-mtls[]
