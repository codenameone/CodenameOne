# Python twin of security-java-041 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Jwt, KeyGenerator


def snippet(claims):
    # tag::security-java-041[]
    kp   = KeyGenerator.rsa(2048)
    rs   = Jwt.sign(claims, kp.getPrivateKey(), Jwt.RS256)
    read = Jwt.parse(rs)
    ok   = read.verify(kp.getPublicKey())
    # end::security-java-041[]
