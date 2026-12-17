# Python twin of platformer-ghost (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import InputLog


def snippet(bestRun, view, level, seed):
    # tag::platformer-ghost[]
    best = InputLog.decode(bestRun, 60 * 60 * 15)
    view.addGhost(level.createWorld(seed), best.toArray(), 110)
    # end::platformer-ghost[]
