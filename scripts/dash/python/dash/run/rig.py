"""A runner in 3D: suit, armour shell and glowing trim on a jointed body,
posed each frame for running, jumping, sliding, falling or cheering, with a
soft shadow under it."""
import math

from java.com.codename1.gaming import Model
from java.com.codename1.gpu import Material

from dash.run import glow, meshes
from dash.run.outfit import mix
from dash.util import i32

_LEAN, _HIP, _THIGH_L, _SHIN_L, _THIGH_R, _SHIN_R, _ARM_L, _FORE_L, _ARM_R, _FORE_R = range(10)
_JOINTS = 10
_THIGH = 0.5
_SHIN = 0.48
_TORSO = 0.54
_UPPER_ARM = 0.3
_STAND = 1.02


def _lofts(*parts):
    b = meshes.builder()
    for p in parts:
        b.loft(*p)
    return b.done()


class Kit:
    """The meshes every runner shares."""

    def __init__(self, quad, g):
        self.quad = quad
        self.shadow = glow.blended(g.shadow, 0x99000000)
        self.torsoSuit = _lofts(
            (0.0, 0.0, [-0.07, 0.04, 0.15, 0.27, 0.38, 0.46, 0.51, 0.55],
             [0.125, 0.14, 0.112, 0.15, 0.205, 0.22, 0.16, 0.085],
             [0.085, 0.09, 0.078, 0.095, 0.11, 0.105, 0.085, 0.065],
             [0.0, 0.0, 0.0, -0.008, -0.016, -0.008, 0.005, 0.01]),
            (0.0, 0.012, [0.53, 0.64], [0.045, 0.04], [0.045, 0.04]))
        self.torsoShell = _lofts(
            (0.0, 0.0, [-0.09, -0.06, 0.07, 0.1], [0.12, 0.145, 0.152, 0.125], [0.08, 0.1, 0.102, 0.085]),
            (0.0, -0.118, [0.29, 0.33, 0.44, 0.47], [0.1, 0.14, 0.165, 0.12], [0.018, 0.025, 0.025, 0.015]),
            (0.0, 0.15, [0.2, 0.23, 0.46, 0.49], [0.09, 0.12, 0.12, 0.09], [0.03, 0.045, 0.045, 0.03]),
            (-0.225, 0.0, [0.4, 0.45, 0.51, 0.535], [0.055, 0.074, 0.072, 0.045], [0.065, 0.082, 0.077, 0.05]),
            (0.225, 0.0, [0.4, 0.45, 0.51, 0.535], [0.055, 0.074, 0.072, 0.045], [0.065, 0.082, 0.077, 0.05]))
        self.torsoGlow = _lofts(
            (0.0, 0.0, [0.0, 0.025], [0.155, 0.155], [0.104, 0.104]),
            (0.0, 0.0, [0.235, 0.25], [0.142, 0.144], [0.094, 0.095], [-0.006, -0.007]),
            (0.0, -0.145, [0.31, 0.45], [0.016, 0.016], [0.006, 0.006]),
            (0.0, 0.198, [0.25, 0.44], [0.022, 0.022], [0.005, 0.005]))
        self.headShell = _lofts(
            (0.0, -0.005, [0.02, 0.06, 0.15, 0.22, 0.27, 0.295], [0.06, 0.088, 0.1, 0.098, 0.08, 0.04],
             [0.07, 0.1, 0.115, 0.112, 0.09, 0.045], [-0.012, -0.008, 0.0, 0.004, 0.008, 0.01]))
        self.headSuit = _lofts(
            (-0.1, 0.01, [0.09, 0.11, 0.17, 0.19], [0.012, 0.02, 0.02, 0.012], [0.03, 0.042, 0.042, 0.03]),
            (0.1, 0.01, [0.09, 0.11, 0.17, 0.19], [0.012, 0.02, 0.02, 0.012], [0.03, 0.042, 0.042, 0.03]),
            (0.0, -0.085, [0.025, 0.05, 0.085], [0.045, 0.06, 0.07], [0.018, 0.025, 0.02]))
        self.headGlow = _lofts(
            (0.0, -0.105, [0.1, 0.115, 0.175, 0.19], [0.07, 0.092, 0.09, 0.072], [0.015, 0.026, 0.026, 0.015],
             [0.006, 0.0, 0.0, 0.006]),
            (0.0, 0.0, [0.25, 0.305], [0.014, 0.01], [0.1, 0.06], [-0.005, 0.01]))
        self.armSuit = _lofts(
            (0.0, 0.0, [0.02, -0.05, -0.2, -0.29], [0.055, 0.062, 0.05, 0.04], [0.055, 0.065, 0.052, 0.042]))
        self.armShell = _lofts((0.0, 0.0, [-0.27, -0.295, -0.33], [0.045, 0.052, 0.04], [0.045, 0.055, 0.045]))
        self.foreSuit = _lofts((0.0, 0.0, [0.0, -0.08, -0.27], [0.042, 0.046, 0.032], [0.044, 0.05, 0.034]))
        self.foreShell = _lofts(
            (0.0, 0.0, [-0.05, -0.08, -0.2, -0.23], [0.044, 0.052, 0.045, 0.036], [0.048, 0.056, 0.048, 0.038]),
            (0.0, -0.005, [-0.255, -0.28, -0.33, -0.36], [0.028, 0.034, 0.034, 0.026],
             [0.032, 0.045, 0.046, 0.034]))
        self.foreGlow = _lofts((0.0, 0.0, [-0.12, -0.14], [0.053, 0.052], [0.058, 0.057]))
        self.thighSuit = _lofts(
            (0.0, 0.0, [0.04, -0.08, -0.3, -0.45, -0.52], [0.08, 0.09, 0.075, 0.058, 0.05],
             [0.085, 0.098, 0.085, 0.062, 0.055], [0.0, -0.006, -0.004, 0.0, 0.0]))
        self.thighShell = _lofts(
            (0.0, -0.045, [-0.43, -0.46, -0.53, -0.56], [0.045, 0.06, 0.058, 0.04], [0.02, 0.032, 0.032, 0.018]))
        self.thighGlow = _lofts((0.0, 0.0, [-0.06, -0.34], [0.014, 0.012], [0.008, 0.008], [-0.1, -0.088]))
        self.shinSuit = _lofts(
            (0.0, 0.0, [0.0, -0.13, -0.3, -0.42, -0.48], [0.052, 0.06, 0.048, 0.036, 0.034],
             [0.056, 0.07, 0.055, 0.04, 0.038], [0.0, 0.01, 0.006, 0.0, 0.0]))
        self.shinShell = _lofts(
            (0.0, 0.0, [-0.05, -0.09, -0.33, -0.38], [0.035, 0.048, 0.04, 0.03], [0.012, 0.018, 0.016, 0.01],
             [-0.058, -0.066, -0.05, -0.042]))
        self.shoe = _lofts(
            (0.0, 0.0, [-0.075, -0.035, 0.005, 0.045], [0.056, 0.058, 0.05, 0.04], [0.15, 0.148, 0.105, 0.055],
             [-0.065, -0.065, -0.035, 0.0]))
        self.sole = _lofts((0.0, 0.0, [-0.1, -0.075], [0.062, 0.062], [0.16, 0.16], [-0.066, -0.066]))


def _sin(deg):
    return math.sin(math.radians(deg))


def _cos(deg):
    return math.cos(math.radians(deg))


def _put(parts, x, y, z, rotX):
    for p in parts:
        p.setPosition(x, y, z)
        p.setRotation(rotX, 0.0, 0.0)


class Rig:
    def __init__(self, k, o):
        suit = Material(Material.Type.PHONG).setColor(o.suit).setShininess(10.0)
        shell = Material(Material.Type.PHONG).setColor(o.shell).setShininess(40.0)
        helmet = Material(Material.Type.PHONG).setColor(mix(o.shell, o.suit, 0.3)).setShininess(90.0)
        kicks = Material(Material.Type.PHONG).setColor(mix(o.shell, i32(0xffffffff), 0.8)).setShininess(50.0)
        lit = Material(Material.Type.UNLIT).setColor(o.trim)
        self._torso = [Model(k.torsoSuit, suit), Model(k.torsoShell, shell), Model(k.torsoGlow, lit)]
        self._head = [Model(k.headShell, helmet), Model(k.headSuit, suit), Model(k.headGlow, lit)]
        self._arm = [[Model(k.armSuit, suit), Model(k.armShell, shell)] for _ in range(2)]
        self._fore = [[Model(k.foreSuit, suit), Model(k.foreShell, shell), Model(k.foreGlow, lit)] for _ in range(2)]
        self._thigh = [[Model(k.thighSuit, suit), Model(k.thighShell, shell), Model(k.thighGlow, lit)]
                       for _ in range(2)]
        self._shin = [[Model(k.shinSuit, suit), Model(k.shinShell, shell)] for _ in range(2)]
        self._foot = [[Model(k.shoe, kicks), Model(k.sole, lit)] for _ in range(2)]
        self._shadow = Model(k.quad, k.shadow)
        self._shadow.setRotation(-90.0, 0.0, 0.0)
        self._all = [self._shadow] + self._torso + self._head
        for s in range(2):
            self._all += self._arm[s] + self._fore[s] + self._thigh[s] + self._shin[s] + self._foot[s]
        self._pose = [0.0] * _JOINTS
        self._want = [0.0] * _JOINTS
        self._phase = 0.0
        self._running(0.0)
        self._pose = list(self._want)

    def addTo(self, view):
        for m in self._all:
            view.addModel(m)

    def setVisible(self, v):
        for m in self._all:
            m.setVisible(v)

    def pose(self, x, y, z, alive, finished, air, slide, speed, dt):
        self._phase += dt * (5.0 + 6.0 * min(1.6, speed))
        if not alive:
            self._set(84.0, 0.16)
            self._legs(-80.0, 0.0, -96.0, -10.0)
            self._arms(165.0, 0.0, 150.0, -10.0)
        elif finished:
            self._set(-4.0, _STAND)
            self._legs(6.0, 6.0, -6.0, -6.0)
            self._arms(170.0, 0.0, 160.0, -10.0)
        elif slide:
            self._set(-62.0, 0.32)
            self._legs(82.0, 0.0, 70.0, -10.0)
            self._arms(-50.0, -20.0, -60.0, -30.0)
        elif air:
            self._set(18.0, _STAND - 0.12)
            self._legs(75.0, 95.0, 25.0, 70.0)
            self._arms(130.0, 20.0, -40.0, 60.0)
        else:
            self._running(self._phase)
        k = min(1.0, dt * (14.0 if alive else 6.0))
        for i in range(_JOINTS):
            self._pose[i] += (self._want[i] - self._pose[i]) * k
        self._place(x, y, z)
        lift = max(0.0, y)
        s = max(0.35, 0.9 - lift * 0.18)
        self._shadow.setScale(s * 1.05, s * 1.3, 1.0)
        self._shadow.setPosition(x, 0.03, z)

    def _running(self, ph):
        sin = math.sin(ph)
        cos = math.cos(ph)
        self._set(14.0, _STAND - 0.05 + abs(cos) * 0.06)
        self._legs(40.0 * sin, 22.0 + 58.0 * (0.5 - 0.5 * sin), -40.0 * sin, 22.0 + 58.0 * (0.5 + 0.5 * sin))
        self._arms(-48.0 * sin, 80.0, 48.0 * sin, 80.0)

    def _set(self, lean, hip):
        self._want[_LEAN] = lean
        self._want[_HIP] = hip

    def _legs(self, tl, bl, tr, br):
        w = self._want
        w[_THIGH_L] = tl
        w[_SHIN_L] = tl - bl
        w[_THIGH_R] = tr
        w[_SHIN_R] = tr - br

    def _arms(self, al, el, ar, er):
        w = self._want
        w[_ARM_L] = al
        w[_FORE_L] = al + el
        w[_ARM_R] = ar
        w[_FORE_R] = ar + er

    def _place(self, x, y, z):
        pose = self._pose
        hipY = y + pose[_HIP]
        lean = pose[_LEAN]
        sinL = _sin(lean)
        cosL = _cos(lean)
        _put(self._torso, x, hipY, z, -lean)
        neck = _TORSO + 0.05
        _put(self._head, x, hipY + cosL * neck, z - sinL * neck, -lean * 0.45)
        sh = _TORSO - 0.065
        shY = hipY + cosL * sh
        shF = sinL * sh
        for s in range(2):
            side = -1.0 if s == 0 else 1.0
            lx = x + side * 0.095
            ta = pose[_THIGH_L if s == 0 else _THIGH_R]
            _put(self._thigh[s], lx, hipY, z, ta)
            kneeY, kneeF = _reach(hipY, 0.0, ta, _THIGH)
            sa = pose[_SHIN_L if s == 0 else _SHIN_R]
            _put(self._shin[s], lx, kneeY, z - kneeF, sa)
            footY, footF = _reach(kneeY, kneeF, sa, _SHIN)
            _put(self._foot[s], lx, footY, z - footF, sa * 0.3)
            ax = x + side * 0.235
            aa = pose[_ARM_L if s == 0 else _ARM_R] + lean * 0.3
            _put(self._arm[s], ax, shY, z - shF, aa)
            elbowY, elbowF = _reach(shY, shF, aa, _UPPER_ARM)
            _put(self._fore[s], ax, elbowY, z - elbowF, pose[_FORE_L if s == 0 else _FORE_R] + lean * 0.3)


def _reach(y, f, a, length):
    return y - _cos(a) * length, f + _sin(a) * length
