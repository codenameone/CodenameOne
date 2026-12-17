# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``CertificateKeys``: the key certificates are signed with.

``lingo.certificates.key`` (a base 64 PKCS#8 key) and
``lingo.certificates.chain`` (comma separated base 64 DER certificates,
the signer's first) name a real one. Without them the server makes a P-256
key and a self-signed certificate the first time it needs one and keeps
them in the ``signing_key`` table, so a restart signs with the same key.

The PDF signer calls it through ``PdfSignatureProvider``, which this class
implements -- natively as any Java interface, under CPython through
``javabridge``.
"""
import base64

from java.com.codename1.backend import Crypto
from java.com.codename1.backend.security.pki import Certificate, DistinguishedName
from java.com.codename1.pdf import PdfSignatureProvider

from lingo import clock, config, db
from lingo.domain import SigningKey

ID = "certificates"


class CertificateKeys(PdfSignatureProvider):
    def __init__(self):
        self.private_key = None
        self.chain = None
        self.algorithm = None

    def load(self, s=None):
        """Reads or makes the key; ``s`` is the caller's session, so a key
        made during a request is saved with it."""
        if self.private_key is not None:
            return
        key = config.get("lingo.certificates.key", "").strip()
        chain = config.get("lingo.certificates.chain", "").strip()
        if key and chain:
            certs = []
            for part in chain.split(","):
                if part.strip():
                    certs.append(base64.b64decode(part.strip()))
            self._use(base64.b64decode(key), certs)
            return
        own = s is None
        if own:
            s = db.session()
        try:
            row = s.get(SigningKey, ID)
            if row is None:
                generated = bytes(Crypto.generateEcKey(Crypto.P256))
                cert = Certificate.selfSigned(DistinguishedName.parse("CN=Lingo Certificates,O=Lingo"),
                                              generated, 3650)
                row = SigningKey(id=ID, private_key=generated, certificate=bytes(cert.getEncoded()),
                                 created_at=clock.wall())
                s.add(row)
                if own:
                    s.commit()
                else:
                    s.flush()
            self._use(bytes(row.private_key), [bytes(row.certificate)])
        finally:
            if own:
                s.close()

    def _use(self, key, certs):
        probe = b"\x01\x02\x03"
        try:
            Crypto.sign(Crypto.ES256, key, probe)
            self.algorithm = "EC"
        except OSError:
            Crypto.sign(Crypto.RS256, key, probe)
            self.algorithm = "RSA"
        self.chain = certs
        self.private_key = key

    def certificate(self, s=None):
        self.load(s)
        return self.chain[0]

    def getKeyAlgorithm(self):
        self.load()
        return self.algorithm

    def getCertificateChain(self):
        self.load()
        return self.chain

    def sign(self, data):
        self.load()
        return Crypto.sign(Crypto.ES256 if self.algorithm == "EC" else Crypto.RS256, self.private_key, bytes(data))


def verify(pdf_algorithm, public_key, data, signature):
    try:
        algorithm = Crypto.ES256 if pdf_algorithm is not None and str(pdf_algorithm).endswith("ECDSA") \
            else Crypto.RS256
        return bool(Crypto.verify(algorithm, public_key, data, signature))
    except OSError:
        return False


_keys = []


def keys():
    if not _keys:
        _keys.append(CertificateKeys())
    return _keys[0]


def reset_for_tests():
    del _keys[:]
