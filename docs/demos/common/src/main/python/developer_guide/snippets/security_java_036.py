# Python twin of security-java-036 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import Hash


def snippet(part1, part2):
    # tag::security-java-036[]
    # One-shot
    digest = Hash.sha256(b"hello")
    hex = Hash.toHex(digest)          # 64-character lowercase hex
    back = Hash.fromHex(hex)           # round-trip helper

    # Streaming
    h = Hash.create(Hash.SHA256)
    h.update(part1)
    h.update(part2)
    full = h.digest()                    # hash is reset after digest()
    # end::security-java-036[]
