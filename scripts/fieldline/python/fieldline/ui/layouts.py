"""How much room there is, and whose look the app wears.

The app is laid out for a phone. Two things change that, and both are asked
here so that no screen works them out for itself:

- wide(): the window is as wide as a tablet on its side, a desktop window or
  a browser. The admin console then shows its navigation and a list with its
  detail side by side; every other screen keeps its column and stops it
  growing past column().
- desktopLook(): the platform's own desktop theme is installed -- macOS Aqua,
  Windows Fluent or GNOME Adwaita, chosen by the ``nativeTheme=native`` build
  hint. The admin console then dresses its controls in that theme's buttons,
  fields and lists with dress(), and keeps the app's own styles only for what
  a desktop has no control for: the charts and the numbers.

Both are read when a screen is built. A window that is resized across the
line, or a device that is turned, rebuilds the screen: see onChange().
"""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.ui.plaf import Style, UIManager

# A window at least this wide, in millimetres, is laid out side by side. A
# phone on its side is narrower; a tablet on its side is not.
_WIDE_MM = 165.0
# The widest a column of text and controls is left to grow.
_COLUMN_MM = 150.0

# The app's own style names, and the name each goes by under a desktop theme.
# Those are declared at the end of theme.css, each deriving from the native
# control it stands for.
_DRESSED = ("WlForm", "WlPage", "WlList", "WlPrimary", "WlSecondary", "WlDanger",
            "WlLink", "WlField", "WlFieldHint", "WlRow", "WlRowPicked", "WlRowIcon", "WlRowTitle",
            "WlRowDetail", "WlRowValue", "WlSection", "WlHeading", "WlText", "WlMuted", "WlLabel",
            "WlTitle", "WlError", "WlNotice", "WlPanel", "WlFact", "WlFactLabel", "WlFactValue",
            "WlFactTotal", "WlSegments", "WlSegment", "WlTile", "WlStat", "WlStatValue",
            "WlStatLabel", "WlChartValue", "WlChartAxis", "WlAmount", "WlBannerIcon",
            "WlBannerTitle", "WlBannerText", "WlAlert", "WlSide", "WlSideItem", "WlSidePicked",
            "WlSideLabel", "WlSideName", "WlSideDetail", "WlPaneBar", "WlPaneTitle", "WlMaster",
            "WlBarButton", "WlHomeBar")
_DESKTOP = {name: "WlDesk" + name[2:] for name in _DRESSED}


def wide():
    """Whether there is room to lay a screen out side by side."""
    return CN.getDisplayWidth() >= CN.convertToPixels(_WIDE_MM)


def column():
    """The widest a single column of content is drawn, in pixels."""
    return CN.convertToPixels(_COLUMN_MM)


def columns(width, millimetres, most):
    """How many columns of ``millimetres`` each fit in ``width`` pixels: at
    least one, and no more than ``most``."""
    fit = width // max(1, CN.convertToPixels(float(millimetres)))
    return max(1, min(most, fit))


def desktopLook():
    """Whether the platform's desktop theme is the one under the app's own.

    The three desktop themes are the only ones installed on a desktop that
    mark themselves as a platform's defaults; a desktop build that kept the
    legacy theme, a phone and a tablet all answer false and keep the app's
    look everywhere."""
    return CN.isDesktop() and UIManager.getInstance().isThemeConstant("nativeThemeDefaultsBool", False)


def dress(root):
    """Dresses everything under ``root`` in the desktop theme, when there is
    one: each component styled by the app takes the twin of its style that
    derives from the platform's control, and whatever scrolls shows the
    platform's scrollbar. Does nothing anywhere else.

    It is done to a finished tree rather than where each piece is made, so
    that the screens are written once, for a phone, and the console alone
    decides what a desktop makes of them."""
    if not desktopLook():
        return
    _dressed(root)


def _dressed(component):
    twin = _DESKTOP.get(component.getUIID())
    if twin is not None:
        component.setUIID(twin)
        if isinstance(component, Label):
            _redraw(component)
    if isinstance(component, SpanLabel):
        text = _DESKTOP.get(component.getTextUIID())
        if text is not None:
            component.setTextUIID(text)
        return
    if isinstance(component, Container):
        if component.isScrollableY():
            component.setScrollVisible(True)
        # A row that is one button is still a container of labels.
        for i in range(component.getComponentCount()):
            _dressed(component.getComponentAt(i))


def _redraw(label):
    # Draws the icon of ``label`` again in the colours of the style it now
    # has: an icon is an image, made once from the style the label had then.
    icon = label.getIcon()
    if not isinstance(icon, FontImage):
        return
    glyph = icon.getText()
    pixels = 0.0 if icon.getFont() is None else icon.getFont().getPixelSize()
    if glyph is None or len(glyph) != 1 or pixels <= 0:
        return
    FontImage.setMaterialIcon(label, glyph, pixels * 100.0 / CN.convertToPixels(100.0))


def centre(page, margin):
    """Keeps the content of ``page`` in a column no wider than column(), in the
    middle of however much room there is: called by the page as it is laid
    out, with the side padding its style gave it, in pixels."""
    side = max(margin, (page.getWidth() - column()) // 2)
    style = page.getAllStyles()
    now = page.getUnselectedStyle()
    if now.getPaddingLeftNoRTL() != side or now.getPaddingRightNoRTL() != side:
        style.setPaddingUnitLeft(Style.UNIT_TYPE_PIXELS)
        style.setPaddingUnitRight(Style.UNIT_TYPE_PIXELS)
        style.setPaddingLeft(side)
        style.setPaddingRight(side)


def onChange(form, rebuild):
    """Calls ``rebuild`` when ``form`` stops being wide or starts to be, which
    is a window dragged across the line or a tablet turned. The screen was
    built for the room there was; it is built again for the room there is."""
    was = [wide()]

    def resized(e):
        now = wide()
        if now != was[0]:
            was[0] = now
            # After the event: the form is in the middle of being resized.
            CN.callSerially(rebuild)

    form.addSizeChangedListener(resized)
