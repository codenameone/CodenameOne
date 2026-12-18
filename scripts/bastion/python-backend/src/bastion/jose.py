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
"""The signing keys and the JWTs, from the Codename One backend the Java
server signs with.

``AuthorizationServerKeys``, ``DefaultJwtEncoder`` and ``DefaultJwtDecoder``
are the classes the Java server's authorization server uses, imported the
Codename One way under ``java.``. So the tokens this server issues are the
same RS256 (or ES256) JWTs, read from the same key files under the same
settings, and its ``/oauth2/jwks`` is the same document. Natively they are
part of the backend runtime the server is linked with; under CPython the
tests put the backend jar on javabridge's class path.

A Java member named after a Python keyword is reached with a trailing
underscore (``JwsHeader.with_``), natively and under JPype alike.
"""
import base64
import hashlib

from java.com.codename1.backend import Crypto
from java.com.codename1.backend.security.crypto import Jwk, JwkSet, KeyFiles
from java.com.codename1.backend.security.oauth2.core import OAuth2Parameters
from java.com.codename1.backend.security.oauth2.jose.jws import SignatureAlgorithm
from java.com.codename1.backend.security.oauth2.jwt import (DefaultJwtDecoder, DefaultJwtEncoder, JwsHeader,
                                                           JwtClaimsSet, JwtEncoderParameters)
from java.com.codename1.backend.security.oauth2.server.authorization import AuthorizationServerKeys
from java.java.util import ArrayList

from bastion import config

KEYS = "cn1.security.authorizationserver.jwk.keys"
KEY_IDS = "cn1.security.authorizationserver.jwk.key-ids"
VERIFICATION_KEYS = "cn1.security.authorizationserver.jwk.verification-keys"

_state = {}


def _entries(listed):
    """The comma-separated entries of a setting, trimmed, empty ones kept
    so that a list of ids lines up with its list of files."""
    if listed is None or not listed.strip():
        return []
    return [e.strip() for e in listed.split(",")]


def _load():
    """``AuthorizationServerKeys.load``: the configured keys, the signing
    one first; on a development profile with none, one made now."""
    keys = []
    paths = _entries(config.get(KEYS, ""))
    key_ids = _entries(config.get(KEY_IDS, ""))
    if len(key_ids) > len(paths):
        raise RuntimeError("%s names %d ids for %d keys in %s" % (KEY_IDS, len(key_ids), len(paths), KEYS))
    for i in range(len(paths)):
        path = paths[i]
        if not path:
            continue
        key = Jwk.ofPrivateKey(KeyFiles.readPrivateKey(path))
        kid = key_ids[i] if i < len(key_ids) else ""
        keys.append(AuthorizationServerKeys.usable(key.withKeyId(kid) if kid else key, path))
    if not keys:
        if not config.is_development():
            raise RuntimeError("The authorization server has no key to sign tokens with. Make one with\n"
                               "    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out signing.pem\n"
                               "and set " + KEYS + " to its path.")
        print("cn1: WARNING: " + KEYS + " is not set; the authorization server signs with a key made just "
              "now, and every token it issues stops verifying when this process ends. Development only.")
        keys.append(AuthorizationServerKeys.usable(Jwk.ofPrivateKey(Crypto.generateRsaKey(2048)),
                                                   "the generated key"))
    for path in _entries(config.get(VERIFICATION_KEYS, "")):
        if not path:
            continue
        if path.endswith(".json"):
            found = JwkSet.parse(KeyFiles.read(path)).getKeys()
            for i in range(int(found.size())):
                keys.append(_verifying(found.get(i), path))
        else:
            keys.append(_verifying(Jwk.ofPem(KeyFiles.read(path)), path))
    return keys


def _verifying(key, where):
    if key.isPrivate():
        raise RuntimeError(VERIFICATION_KEYS + " takes public keys, and " + where + " holds a private one")
    return key


def check_configuration():
    """Loads the keys now, so a server without one fails at start-up as the
    Java one does. A generated development key is still made lazily."""
    if not config.is_development():
        _ready()


def _ready():
    """The keys, loaded on first use: a generated development key costs an
    RSA key generation that start-up need not wait for."""
    if "keys" not in _state:
        keys = _load()
        java_keys = ArrayList()
        for k in keys:
            java_keys.add(k)
        signing = None
        for k in keys:
            if k.isPrivate() and AuthorizationServerKeys.algorithm(k) is not None:
                signing = k
                break
        if signing is None:
            raise RuntimeError("There is no private key to sign with")
        source = AuthorizationServerKeys.of(java_keys)
        _state["signing"] = signing
        _state["algorithm"] = SignatureAlgorithm.from_(str(AuthorizationServerKeys.algorithm(signing)))
        _state["encoder"] = DefaultJwtEncoder(source)
        _state["decoder"] = DefaultJwtDecoder.withJwkSource(source).build()
        _state["set"] = source
        _state["keys"] = keys
    return _state


def algorithms():
    """The algorithms the signing keys sign with, for the metadata."""
    out = []
    for k in _ready()["keys"]:
        a = AuthorizationServerKeys.algorithm(k)
        if a is not None and str(a) not in out:
            out.append(str(a))
    return out


def jwks_json():
    """``/oauth2/jwks``: the public half of every key, as JSON text."""
    keys = _ready()["keys"]
    java_keys = ArrayList()
    for k in keys:
        java_keys.add(k)
    return str(JwkSet(java_keys).toJson())


def sign(claims, token_type):
    """A JWT of ``claims`` (name to str, int or list of str), signed with
    the signing key; its header names the key and ``typ``."""
    st = _ready()
    b = JwtClaimsSet.builder()
    for name in claims:
        value = claims[name]
        if isinstance(value, list):
            v = ArrayList()
            for each in value:
                v.add(each)
            b.claim(name, v)
        else:
            b.claim(name, value)
    header = JwsHeader.with_(st["algorithm"]).keyId(st["signing"].getKeyId()).type(token_type).build()
    return str(st["encoder"].encode(JwtEncoderParameters.from_(header, b.build())).getTokenValue())


def verify(token):
    """The claims of a token one of the keys signed, or None when it is not
    one, has expired or is not valid yet. ``exp`` and ``nbf`` are checked by
    the decoder, with its clock skew, as for the Java server."""
    try:
        jwt = _ready()["decoder"].decode(token)
    except Exception:
        return None
    aud = []
    claim = jwt.getClaim("aud")
    if claim is not None:
        if isinstance(claim, str):
            aud.append(claim)
        else:
            for i in range(int(claim.size())):
                aud.append(str(claim.get(i)))
    amr = []
    claim = jwt.getClaim("amr")
    if claim is not None:
        if isinstance(claim, str):
            amr.append(claim)
        else:
            for i in range(int(claim.size())):
                amr.append(str(claim.get(i)))
    at = jwt.getClaim("auth_time")
    sub = jwt.getClaimAsString("sub")
    iss = jwt.getClaimAsString("iss")
    return {"sub": None if sub is None else str(sub), "iss": None if iss is None else str(iss), "aud": aud,
            "scope": str(jwt.getClaimAsString("scope") or ""),
            "jti": str(jwt.getClaimAsString("jti") or ""), "typ": str(jwt.getHeaders().get("typ") or ""),
            "amr": amr, "auth_time": None if at is None else int(str(at))}


def random(nbytes):
    """``OAuth2Parameters.random``: a URL-safe random string."""
    return str(OAuth2Parameters.random(nbytes))


def left_half(token):
    """OpenID Connect's ``at_hash``: the left half of the token's SHA-256,
    as ``OAuth2AuthorizationServer.leftHalf`` makes it."""
    digest = hashlib.sha256(token.encode("utf-8")).digest()
    return base64.urlsafe_b64encode(digest[:len(digest) // 2]).decode("ascii").rstrip("=")
