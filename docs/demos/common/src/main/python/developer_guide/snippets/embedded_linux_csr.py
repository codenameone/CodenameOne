# Python twin of embedded-linux-csr (Embedded-Linux.asciidoc).
from java.com.codename1.security import CertificateRequest, KeyGenerator, Signature


def snippet(deviceId):
    # tag::embedded-linux-csr[]
    keys = KeyGenerator.ec(256)
    csr = (CertificateRequest(keys.getPublicKey().getEncoded(), "EC")
            .commonName(deviceId)
            .dnsName(deviceId + ".local")
            .sign(lambda data: Signature.sign(Signature.SHA256_WITH_ECDSA, keys.getPrivateKey(), data)))
    pem = CertificateRequest.toPem(csr)
    # Send pem to the enrollment endpoint, store the certificate it returns.
    # end::embedded-linux-csr[]
