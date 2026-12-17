# Python twin of platformer-record (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import InputLog


def snippet(view):
    # tag::platformer-record[]
    log = InputLog()

    def next(world, local):
        log.add(local)
        return [local]
    view.setInputSource(next)
    # ...when the level ends, upload this text with the score:
    upload = log.encode()
    # end::platformer-record[]
