"""Soft light for the 3D track: a round glow, a streak, a star glint and a
drop shadow, drawn once into small textures and used on camera-facing
sprites."""
import math

from java.com.codename1.gaming import Model
from java.com.codename1.gpu import Material, RenderState, Texture
from java.com.codename1.util import MathUtil

from dash.util import i32


class Glow:
    def __init__(self, d):
        self.soft = _texture(d, 64, 64, 0)
        self.streak = _texture(d, 64, 32, 1)
        self.glint = _texture(d, 64, 64, 2)
        self.shadow = _texture(d, 64, 64, 3)


def additive(tex, argb):
    rs = (RenderState.transparent().setBlendMode(RenderState.BlendMode.ADDITIVE)
          .setDepthWrite(False).setCullMode(RenderState.CullMode.NONE))
    return Material(Material.Type.UNLIT).setTexture(tex).setColor(i32(argb)).setRenderState(rs)


def blended(tex, argb):
    rs = RenderState.transparent().setDepthWrite(False).setCullMode(RenderState.CullMode.NONE)
    return Material(Material.Type.UNLIT).setTexture(tex).setColor(i32(argb)).setRenderState(rs)


def sprite(quad, mat, x, y, z, w, h):
    m = Model(quad, mat)
    m.setScale(w, h, 1.0)
    m.setPosition(x, y, z)
    return m


def face(m, cam):
    """Turns a sprite about its vertical axis to face the camera."""
    dx = cam.getEyeX() - m.getX()
    dz = cam.getEyeZ() - m.getZ()
    if dx * dx + dz * dz < 1e-6:
        return
    yaw = math.degrees(MathUtil.atan2(dx, dz))
    m.setRotation(m.getRotationX(), yaw, m.getRotationZ())


def _clamp(f):
    return 0.0 if f < 0.0 else 1.0 if f > 1.0 else f


def _texture(d, w, h, kind):
    px = [0] * (w * h)
    for y in range(h):
        fy = (y + 0.5) / h * 2.0 - 1.0
        for x in range(w):
            fx = (x + 0.5) / w * 2.0 - 1.0
            rgb = 0xffffff
            if kind == 1:
                across = _clamp(1.0 - abs(fy))
                along = _clamp((1.0 - abs(fx)) * 4.0)
                a = across * across * along
            elif kind == 2:
                r = math.sqrt(fx * fx + fy * fy)
                core = _clamp(1.0 - r * 2.2)
                rays = (_clamp(1.0 - abs(fx) * 14.0) * _clamp(1.0 - abs(fy))
                        + _clamp(1.0 - abs(fy) * 14.0) * _clamp(1.0 - abs(fx)))
                halo = _clamp(1.0 - r)
                a = _clamp(core * core + rays * 0.9 + halo * halo * 0.25)
            else:
                k = _clamp(1.0 - math.sqrt(fx * fx + fy * fy))
                if kind == 3:
                    rgb = 0
                    a = k * k * (3.0 - 2.0 * k)
                else:
                    a = k * k * k + k * 0.15
            px[y * w + x] = i32((int(_clamp(a) * 255.0) << 24) | rgb)
    t = d.createTexture(w, h, px)
    t.setFilter(Texture.Filter.LINEAR)
    return t
