"""The particle effects of a battle, built on ``ParticleEmitter``: fire and
smoke for explosions, sparks for blows, a shimmer for spawns and magic, dust
for footfalls. Purely cosmetic -- the rules never see any of it."""
from java.com.codename1.gaming import ParticleEmitter

from skirmish.util import i32


class Effects:
    def __init__(self, device, view):
        self._fire = (ParticleEmitter(device, 220).setColor(i32(0xffff8a2a)).setAdditive(True)
                      .setSpeed(2.0, 7.0).setLifetime(0.25, 0.6).setSize(0.9, 0.2)
                      .setGravity(1.5).setDrag(3.0))
        self._smoke = (ParticleEmitter(device, 140).setColor(i32(0xc0585450)).setAdditive(False)
                       .setSpeed(0.6, 2.2).setLifetime(0.8, 1.6).setSize(0.8, 2.2)
                       .setGravity(1.2).setDrag(1.5))
        self._sparks = (ParticleEmitter(device, 160).setColor(i32(0xfffff1b0)).setAdditive(True)
                        .setSpeed(2.5, 6.0).setLifetime(0.12, 0.3).setSize(0.22, 0.05)
                        .setGravity(-9.0).setDrag(1.0))
        self._magic = (ParticleEmitter(device, 160).setColor(i32(0xff7fb4ff)).setAdditive(True)
                       .setSpeed(0.4, 1.6).setLifetime(0.4, 0.9).setSize(0.45, 0.1)
                       .setGravity(2.5).setDrag(1.0))
        self._dust = (ParticleEmitter(device, 120).setColor(i32(0x90c2a77a)).setAdditive(False)
                      .setSpeed(0.6, 1.8).setLifetime(0.4, 0.8).setSize(0.35, 0.9)
                      .setGravity(0.4).setDrag(3.0).setDirection(0.0, 0.3, 0.0, 85.0))
        self._arrows = (ParticleEmitter(device, 160).setColor(i32(0xffe8e0c8)).setAdditive(True)
                        .setSpeed(14.0, 18.0).setLifetime(0.35, 0.55).setSize(0.18, 0.12)
                        .setGravity(-12.0).setDrag(0.0).setDirection(0.0, -1.0, 0.0, 12.0))
        self._smoke.addTo(view)
        self._dust.addTo(view)
        self._fire.addTo(view)
        self._sparks.addTo(view)
        self._magic.addTo(view)
        self._arrows.addTo(view)

    def explosion(self, x, y, z, size):
        """A fireball or a falling tower: flame, then smoke, then sparks."""
        n = int(14 + size * 10)
        self._fire.setSize(0.6 * size, 0.15 * size)
        self._fire.burst(x, y + 0.3, z, n)
        self._smoke.burst(x, y + 0.4, z, n // 2)
        self._sparks.burst(x, y + 0.4, z, n // 2)
        self._dust.burst(x, 0.1, z, n // 3)

    def hit(self, x, y, z):
        """A blow landing."""
        self._sparks.burst(x, y, z, 6)

    def spawn(self, x, z, mine):
        """Something appearing on the field, tinted by team."""
        self._magic.setColor(i32(0xff7fb4ff if mine else 0xffff8f7f))
        self._magic.burst(x, 0.2, z, 18)
        self._dust.burst(x, 0.05, z, 8)

    def cast(self, x, y, z, argb):
        """A spell cast: the cast flash."""
        self._magic.setColor(argb)
        self._magic.burst(x, y, z, 10)

    def trail(self, x, y, z):
        """One trail puff behind a fireball."""
        self._fire.setSize(0.5, 0.1)
        self._fire.burst(x, y, z, 2)

    def volley(self, x, z, radius, count, r):
        """Arrows dropping from the sky onto ``(x, z)``, spread over
        ``radius``."""
        for i in range(count):
            ox = (r.nextFloat() * 2.0 - 1.0) * radius
            oz = (r.nextFloat() * 2.0 - 1.0) * radius
            self._arrows.burst(x + ox, 6.0, z + oz, 1)

    def dust(self, x, z):
        self._dust.burst(x, 0.05, z, 3)

    def update(self, dt, camera):
        self._fire.update(dt, camera)
        self._smoke.update(dt, camera)
        self._sparks.update(dt, camera)
        self._magic.update(dt, camera)
        self._dust.update(dt, camera)
        self._arrows.update(dt, camera)
