"""The network's primary colour, laid over the theme.

``theme.css`` is compiled with one brand colour. An admin can publish another,
so every style the stylesheet paints with ``--brand`` (and its pressed and
tinted shades) is repainted here, in the light look and the dark one, from the
published colour. Like ``look``, it reaches the screens built after it; the
caller rebuilds what is on screen."""
import math

from java.com.codename1.ui.plaf import RoundBorder, UIManager
from java.java.util import Hashtable

# Styles whose background is the brand colour.
_FILLED = ("PzHero", "PzPrimary", "PzSidePicked", "Switch.sel#")
# Styles whose text or icon is the brand colour.
_INKED = ("PzLink", "PzBannerIcon", "PzChart", "PzMeter",
          "PzModeBadge", "PzPostActionOn", "PzTag", "PzPostLink", "PzPlay",
          "PzPostAction.press#")
# Styles whose background is a pale tint of the brand colour.
_TINTED = ("PzBannerIcon", "PzModeBadge", "PzTag", "PzField.sel#", "PzLink.press#")
# Styles that darken when pressed.
_PRESSED = ("PzPrimary.press#",)

_applied = -1


def apply(primary):
    """Paints the theme in ``primary`` (0xRRGGBB). Answers whether anything
    changed."""
    global _applied
    if primary == _applied:
        return False
    _applied = primary
    light = mix(primary, 0xffffff, 0.35)
    props = Hashtable()
    _put(props, _FILLED, "bgColor", primary, light)
    _put(props, _INKED, "fgColor", primary, light)
    _put(props, _TINTED, "bgColor", mix(primary, 0xffffff, 0.9), mix(primary, 0x000000, 0.75))
    _put(props, _PRESSED, "bgColor", mix(primary, 0x000000, 0.2), mix(primary, 0xffffff, 0.2))
    # A round or pill background is a border that carries its own colour, which
    # a new background colour does not reach.
    tint = mix(primary, 0xffffff, 0.9)
    darkTint = mix(primary, 0x000000, 0.75)
    _rounded(props, "PzBannerIcon.", tint, darkTint, False)
    _rounded(props, "PzModeBadge.", tint, darkTint, True)
    UIManager.getInstance().addThemeProps(props)
    return True


def _put(props, styles, key, lightColor, darkColor):
    for style in styles:
        # A state is spelled "Name.sel#"; the plain style is "Name.".
        name = style if style.endswith("#") else style + "."
        props.put(name + key, _hex(lightColor))
        props.put("$Dark" + name + key, _hex(darkColor))


def _rounded(props, name, lightColor, darkColor, pill):
    props.put(name + "border", circle(lightColor, pill))
    props.put("$Dark" + name + "border", circle(darkColor, pill))


def circle(color, pill):
    """A circle (or a pill) filled with ``color``."""
    return RoundBorder.create().color(color).rectangle(pill)


def mix(fromColor, toColor, amount):
    """``fromColor`` moved ``amount`` (0..1) of the way to ``toColor``."""
    r = _channel(fromColor >> 16, toColor >> 16, amount)
    g = _channel(fromColor >> 8, toColor >> 8, amount)
    b = _channel(fromColor, toColor, amount)
    return (r << 16) | (g << 8) | b


def _channel(fromColor, toColor, amount):
    a = fromColor & 0xff
    b = toColor & 0xff
    return int(math.floor(a + (b - a) * amount + 0.5)) & 0xff


def _hex(color):
    text = "%x" % (color & 0xffffff)
    return "0" * (6 - len(text)) + text
