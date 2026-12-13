# Python twin of game-development-java-013 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.physics import BodyType, PhysicsWorld


def snippet(dt):
    # tag::game-development-java-013[]
    world = PhysicsWorld(0, 900)   # gravity 900 px/s^2 downward

    # a STATIC floor that never moves
    world.createBox(160, 460, 320, 40, BodyType.STATIC)

    # a DYNAMIC crate affected by gravity and collisions
    crate = world.createBox(160, 0, 32, 32, BodyType.DYNAMIC)
    crate.setRestitution(0.4)   # bounciness
    crate.setFriction(0.5)

    # in update(double dt):
    world.step(dt)
    # end::game-development-java-013[]
