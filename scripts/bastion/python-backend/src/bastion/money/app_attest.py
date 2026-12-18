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
"""``AppAttestVerifier``: verifies Apple App Attest attestations server side.

The token is ``cn1aa1:attest:<keyId b64>:<attestation object b64>``. The
attestation object is CBOR ``{fmt, attStmt: {x5c, receipt}, authData}``,
checked as Apple documents it: the x5c chain reaches the App Attestation
root, the credential certificate carries SHA-256(authData || SHA-256(nonce))
in extension 1.2.840.113635.100.8.2, the key id is SHA-256 of the
credential's EC point, and authData holds the app's rpIdHash, a zero counter,
the environment's AAGUID and the key id. Any other platform goes to the
delegate. Malformed input of any kind is simply not an attestation.
"""
import base64
import hashlib

from java.com.codename1.backend.security.pki import Certificate, CertificateValidator
from java.java.util import ArrayList

APPLE_APP_ATTESTATION_ROOT_CA = (
    "-----BEGIN CERTIFICATE-----\n"
    "MIICITCCAaegAwIBAgIQC/O+DvHN0uD7jG5yH2IXmDAKBggqhkjOPQQDAzBSMSYw\n"
    "JAYDVQQDDB1BcHBsZSBBcHAgQXR0ZXN0YXRpb24gUm9vdCBDQTETMBEGA1UECgwK\n"
    "QXBwbGUgSW5jLjETMBEGA1UECAwKQ2FsaWZvcm5pYTAeFw0yMDAzMTgxODMyNTNa\n"
    "Fw00NTAzMTUwMDAwMDBaMFIxJjAkBgNVBAMMHUFwcGxlIEFwcCBBdHRlc3RhdGlv\n"
    "biBSb290IENBMRMwEQYDVQQKDApBcHBsZSBJbmMuMRMwEQYDVQQIDApDYWxpZm9y\n"
    "bmlhMHYwEAYHKoZIzj0CAQYFK4EEACIDYgAERTHhmLW07ATaFQIEVwTtT4dyctdh\n"
    "NbJhFs/Ii2FdCgAHGbpphY3+d8qjuDngIN3WVhQUBHAoMeQ/cLiP1sOUtgjqK9au\n"
    "Yen1mMEvRq9Sk3Jm5X8U62H+xTD3FE9TgS41o0IwQDAPBgNVHRMBAf8EBTADAQH/\n"
    "MB0GA1UdDgQWBBSskRBTM72+aEH/pwyp5frq5eWKoTAOBgNVHQ8BAf8EBAMCAQYw\n"
    "CgYIKoZIzj0EAwMDaAAwZQIwQgFGnByvsiVbpTKwSga0kP0e8EeDS4+sQmTvb7vn\n"
    "53O5+FRXgeLhpJ06ysC5PrOyAjEAp5U4xDgEgllF7En3VcE3iexZZtKeYnpqtijV\n"
    "oyFraWVIyd/dganmrduC1bmTBGwD\n"
    "-----END CERTIFICATE-----\n")

PREFIX = "cn1aa1:attest:"
NONCE_OID = bytes([0x06, 0x09, 0x2a, 0x86, 0x48, 0x86, 0xf7, 0x63, 0x64, 0x08, 0x02])


def _sha256(b):
    return hashlib.sha256(b).digest()


class AppAttestVerifier:
    def __init__(self, anchors, app_id, production, others):
        self.anchors = list(anchors)
        self.rp_id_hash = _sha256(app_id.encode("utf-8"))
        self.aaguid = ("appattest" if production else "appattestdevelop").encode("utf-8").ljust(16, b"\0")[:16]
        self.others = others

    @staticmethod
    def apple(app_id, production, others):
        return AppAttestVerifier([Certificate.fromPem(APPLE_APP_ATTESTATION_ROOT_CA)], app_id, production, others)

    def verify(self, platform, token, nonce, rooted, attested):
        """``(attested, rooted)``, as ``IntegrityVerifier.Verdict``."""
        if platform != "ios":
            return self.others(platform, token, rooted, attested)
        ok = False
        if nonce is not None and token is not None:
            try:
                ok = self._check(token, nonce)
            except Exception:  # noqa: BLE001 - malformed input is simply not an attestation
                ok = False
        return ok, bool(rooted)

    def _check(self, token, nonce):
        if not token.startswith(PREFIX):
            return False
        rest = token[len(PREFIX):]
        colon = rest.find(":")
        if colon < 0 or rest.find(":", colon + 1) >= 0:
            return False
        key_id = _b64(rest[:colon])
        obj = _b64(rest[colon + 1:])
        if key_id is None or obj is None:
            return False
        decoded = _Cbor(obj).read()
        if not isinstance(decoded, dict):
            return False
        stmt = decoded.get("attStmt")
        auth_data = decoded.get("authData")
        if decoded.get("fmt") != "apple-appattest" or not isinstance(stmt, dict) \
                or not isinstance(auth_data, bytes):
            return False
        x5c = stmt.get("x5c")
        if not isinstance(x5c, list) or len(x5c) == 0:
            return False
        chain = ArrayList()
        for der in x5c:
            if not isinstance(der, bytes):
                return False
            chain.add(Certificate.decode(der))
        anchors = ArrayList()
        for a in self.anchors:
            anchors.add(a)
        # Step 1: the chain reaches a trust anchor (throws otherwise).
        CertificateValidator(anchors).validate(chain)
        cred = chain.get(0)
        # Steps 2-4: the nonce extension.
        if _sha256(auth_data + _sha256(nonce.encode("utf-8"))) != _nonce_extension(bytes(cred.getEncoded())):
            return False
        # Step 5: the key identifier is SHA-256 of the uncompressed EC point.
        spki = bytes(cred.getPublicKey())
        if len(spki) < 65 or spki[len(spki) - 65] != 0x04:
            return False
        if _sha256(spki[len(spki) - 65:]) != key_id:
            return False
        # Steps 6-9: rpIdHash, counter 0, AAGUID, credential id.
        if len(auth_data) < 55 or auth_data[0:32] != self.rp_id_hash:
            return False
        for i in range(33, 37):
            if auth_data[i] != 0:
                return False
        if auth_data[37:53] != self.aaguid:
            return False
        id_length = (auth_data[53] << 8) | auth_data[54]
        return len(auth_data) >= 55 + id_length and auth_data[55:55 + id_length] == key_id


def _b64(standard):
    url = standard.replace("+", "-").replace("/", "_").replace("=", "")
    try:
        return base64.urlsafe_b64decode(url + "=" * (-len(url) % 4))
    except ValueError:
        return None


class _Der:
    def __init__(self, data, at):
        self.start = at
        p = at + 1
        length = data[p]
        p += 1
        if length > 0x80:
            count = length & 0x7f
            if count > 3:
                raise ValueError("DER length")
            length = 0
            for _ in range(count):
                length = (length << 8) | data[p]
                p += 1
        elif length == 0x80:
            raise ValueError("Indefinite DER length")
        self.content_start = p
        self.end = p + length
        if self.end > len(data):
            raise ValueError("Truncated DER")


def _nonce_extension(der):
    cert = _Der(der, 0)
    tbs = _Der(der, cert.content_start)
    at = tbs.content_start
    while at < tbs.end:
        field = _Der(der, at)
        if der[at] == 0xa3:
            lst = _Der(der, field.content_start)
            e = lst.content_start
            while e < lst.end:
                ext = _Der(der, e)
                oid = ext.content_start
                if der[oid:oid + len(NONCE_OID)] == NONCE_OID:
                    value = _Der(der, oid + len(NONCE_OID))
                    if der[value.start] == 0x01:  # critical flag
                        value = _Der(der, value.end)
                    seq = _Der(der, value.content_start)
                    tagged = _Der(der, seq.content_start)
                    octets = _Der(der, tagged.content_start)
                    if der[tagged.start] != 0xa1 or der[octets.start] != 0x04:
                        return None
                    return der[octets.content_start:octets.end]
                e = ext.end
            return None
        at = field.end
    return None


class _Cbor:
    def __init__(self, data):
        self.data = data
        self.at = 0
        self.depth = 0

    def read(self):
        self.depth += 1
        if self.depth > 8:
            raise ValueError("CBOR nested too deeply")
        initial = self._byte()
        major = initial >> 5
        value = self._argument(initial & 0x1f)
        if major == 0:
            out = value
        elif major == 1:
            out = -1 - value
        elif major == 2:
            out = self._bytes(value)
        elif major == 3:
            out = self._bytes(value).decode("utf-8")
        elif major == 4:
            out = [self.read() for _ in range(value)]
        elif major == 5:
            out = {}
            for _ in range(value):
                k = self.read()
                out[k] = self.read()
        else:
            raise ValueError("Unsupported CBOR major type %d" % major)
        self.depth -= 1
        return out

    def _byte(self):
        if self.at >= len(self.data):
            raise ValueError("Truncated CBOR")
        b = self.data[self.at]
        self.at += 1
        return b

    def _bytes(self, length):
        if length > len(self.data) - self.at:
            raise ValueError("Truncated CBOR")
        out = self.data[self.at:self.at + length]
        self.at += length
        return out

    def _argument(self, info):
        if info < 24:
            return info
        if info == 24:
            size = 1
        elif info == 25:
            size = 2
        elif info == 26:
            size = 4
        else:
            raise ValueError("Unsupported CBOR length")
        value = 0
        for _ in range(size):
            value = (value << 8) | self._byte()
        return value


def verifier(app_id, production, others):
    """``MoneyConfig.integrityVerifier``'s App Attest arm."""
    return AppAttestVerifier.apple(app_id, production, others)
