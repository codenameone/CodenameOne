# Python twin of security-java-024 (scripts/developer-guide/guide_languages.rb).
from java.java.lang import SecurityException, System
from java.java.util import LinkedHashMap
from java.com.codename1.security import Jwt


def snippet():
    # tag::security-java-024[]
    claims = LinkedHashMap()
    claims.put("sub", "user-123")
    claims.put("exp", System.currentTimeMillis() // 1000 + 3600)

    # Sign with a shared secret (HS256)
    token = Jwt.signHs256(claims, b"secret")

    # Parse + verify
    parsed = Jwt.parse(token)
    if not parsed.verifyHs256(b"secret"):
        raise SecurityException("bad signature")
    subject = parsed.getClaim("sub")
    # end::security-java-024[]
