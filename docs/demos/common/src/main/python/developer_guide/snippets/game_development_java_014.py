# Python twin of game-development-java-014 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.physics import BodyType
from java.com.codename1.ui.geom import GeneralPath


def snippet(world):
    # tag::game-development-java-014[]
    ramp = GeneralPath()
    ramp.moveTo(0, 0)
    ramp.lineTo(240, 0)
    ramp.lineTo(240, 80)
    ramp.closePath()
    world.createShape(40, 380, ramp, BodyType.STATIC)   # collide with exactly what you draw
    # end::game-development-java-014[]
