# Python twin of security-java-037 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Hash, Hmac


def snippet(part1, part2, secret, message):
    # tag::security-java-037[]
    tag = Hmac.sha256(secret, message)

    # Streaming
    h = Hmac.create(Hash.SHA256, secret)
    h.update(part1)
    h.update(part2)
    tag2 = h.doFinal()
    # end::security-java-037[]
