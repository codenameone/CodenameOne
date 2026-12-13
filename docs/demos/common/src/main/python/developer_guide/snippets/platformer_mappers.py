# Python twin of platformer-mappers (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer.view import InputMapper


def snippet(view):
    # tag::platformer-mappers[]
    p1 = InputMapper.forPlayer(0)
    p2 = InputMapper.forPlayer(1)
    p1.setAlwaysRun(True)
    view.setPlayerMappers(p1, p2)
    view.setFrameAllPlayers(True)
    # end::platformer-mappers[]
