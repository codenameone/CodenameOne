"""The type and the palette of everything painted in code -- the HUD, the
card faces, the portraits -- matching ``theme.css``. The type is the
platform's own (San Francisco, Roboto) through the native font names, so it
renders as crisply as the system's own screens and ships no file."""
from java.com.codename1.ui import CN, Font

BG = 0x0b0e13
SURFACE = 0x141922
SURFACE_2 = 0x1c2330
LINE = 0x2a3342
TEXT = 0xf3f1ec
MUTED = 0x8b95a5
GOLD = 0xd6b46a
GOLD_LIGHT = 0xe8cd8f
GOOD = 0x2fbf86
DANGER = 0xe5484d


def signed(v):
    """An ARGB colour as Java's signed int."""
    v = v & 0xffffffff
    return v - (1 << 32) if v >= (1 << 31) else v


def title(mm):
    """Bold, for names, numbers and titles, at ``mm`` millimetres."""
    return titlePx(CN.convertToPixels(float(mm)))


def body(mm):
    """Regular, for everything else."""
    return bodyPx(CN.convertToPixels(float(mm)))


def light(mm):
    """Light, for big numbers."""
    return _font("native:MainLight", CN.convertToPixels(float(mm)))


def titlePx(px):
    return _font("native:MainBold", px)


def bodyPx(px):
    return _font("native:MainRegular", px)


def _font(nativeName, px):
    if Font.isNativeFontSchemeSupported():
        f = Font.createTrueTypeFont(nativeName, nativeName)
        if f is not None:
            return f.derive(float(max(6.0, px)), Font.STYLE_PLAIN)
    return Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_MEDIUM)
