# Python twin of platformer-headless (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import Fx, Input


def snippet(level):
    # tag::platformer-headless[]
    world = level.createWorld(42)
    for t in range(120):
        # Two seconds of holding right, with a jump on tick 30.
        bits = Input.RIGHT
        if t == 30:
            bits |= Input.JUMP
        world.step(bits)
    x = Fx.floor(world.getPlayer().getBody().x)
    fingerprint = world.hash()
    # end::platformer-headless[]
