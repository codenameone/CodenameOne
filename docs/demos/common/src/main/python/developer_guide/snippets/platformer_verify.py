# Python twin of platformer-verify (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import InputLog, LevelData, Replay


def snippet(levelJson, upload, seed, claimedTicks):
    # tag::platformer-verify[]
    level = LevelData.parse(levelJson)
    log = InputLog.decode(upload, 60 * 60 * 15)
    r = Replay.run(level, seed, log)
    genuine = r.isComplete() and r.getTicks() == claimedTicks
    # end::platformer-verify[]
