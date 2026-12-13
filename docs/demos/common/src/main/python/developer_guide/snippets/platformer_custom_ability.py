# Python twin of platformer-custom-ability.
from java.com.codename1.gaming.platformer import Ability, Actor, Fx, Input, PlatformWorld


# tag::platformer-custom-ability[]
class FloatAbility(Ability):
    # Holding UP while airborne halves gravity: a simple float.
    def process(self, c, world):
        if not c.getBody().isGrounded() and c.held(Input.UP) and c.getBody().vy > 0:
            c.getBody().vy -= Fx.ratio(1, 8)
# end::platformer-custom-ability[]
