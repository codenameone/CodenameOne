# Python twin of platformer-fx (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.gaming.platformer import Fx


def snippet():
    # tag::platformer-fx[]
    speed = Fx.ratio(3, 2)        # 1.5 pixels a tick
    pos = Fx.of(64)               # 64 pixels
    pos += Fx.mul(speed, Fx.of(10))   # ten ticks later: 79 pixels
    pixels = Fx.floor(pos)
    # end::platformer-fx[]
