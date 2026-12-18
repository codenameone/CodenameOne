# Python twin of platformer-add-ability (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import Ability, Actor, Fx, Input, PlatformWorld


# The FloatAbility of platformer-custom-ability, here so this twin stands alone.
class FloatAbility(Ability):
    # Holding UP while airborne halves gravity: a simple float.
    def process(self, c, world):
        if not c.getBody().isGrounded() and c.held(Input.UP) and c.getBody().vy > 0:
            c.getBody().vy -= Fx.ratio(1, 8)


def snippet(world):
    # tag::platformer-add-ability[]
    world.getPlayer().addAbility(FloatAbility())
    # end::platformer-add-ability[]
