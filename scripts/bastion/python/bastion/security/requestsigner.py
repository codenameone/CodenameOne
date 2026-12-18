"""Signs a request with the device key.

The server checks the signature over the method, the path, a digest of the
body, the idempotency key, a nonce and the time (SignedRequest, in the
shared module, writes the text both sides sign). A copied request cannot be
replayed, nor its amount or payee changed.
"""
from java.com.codename1.mapping import Mappers
from java.com.codename1.security import Hash, SecureRandom, Signature
from java.com.codename1.util import Base64
from java.com.codenameone.examples.bastion.api import SignedRequest
from java.java.lang import System

from bastion.net import session
from bastion.security import devicekey


def sign(method, target, idempotencyKey, body):
    """The signature header for a request, or None when this device has no
    key for the signed-in account."""
    ident = devicekey.deviceId()
    if ident is None or not devicekey.ownedBy(session.username()):
        return None
    key = devicekey.privateKey()
    if key is None:
        return None
    return header(ident, key, method, target, idempotencyKey, bodyBytes(body), nonce(),
                  System.currentTimeMillis())


def bodyBytes(body):
    """The body as it goes over the wire: the JSON the REST client writes."""
    if body is None:
        return b""
    return Mappers.toJson(body).encode("utf-8")


def header(ident, privateKey, method, target, idempotencyKey, body, once, ts):
    text = SignedRequest.canonical(method, target, Hash.sha256(body), idempotencyKey, once, ts)
    der = Signature.sign(Signature.SHA256_WITH_ECDSA, privateKey, text.encode("utf-8"))
    return SignedRequest.header(ident, ts, once, Base64.encodeUrlSafe(jose(der)))


def jose(der):
    """A DER ECDSA signature as the 64 bytes of r and s that JOSE uses."""
    der = bytes(der)
    if der is None or len(der) < 8 or der[0] != 0x30:
        raise ValueError("not a DER ECDSA signature")
    at = 2 + (der[1] & 0x7f) if (der[1] & 0x80) != 0 else 2
    out = bytearray(64)
    for part in range(2):
        if der[at] != 0x02:
            raise ValueError("not a DER ECDSA signature")
        length = der[at + 1]
        start = at + 2
        begin = start
        n = length
        while n > 32 and der[begin] == 0:
            begin += 1
            n -= 1
        if n > 32:
            raise ValueError("not a P-256 signature")
        out[part * 32 + 32 - n:part * 32 + 32] = der[begin:begin + n]
        at = start + length
    return bytes(out)


def nonce():
    return Base64.encodeUrlSafe(SecureRandom.bytes(16))


def idempotencyKey():
    """A key for one money action: a retry of the same action carries the
    same key, so the server runs it once."""
    return Base64.encodeUrlSafe(SecureRandom.bytes(18))
