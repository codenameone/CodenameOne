"""Phone or desktop: the width at which the app lays itself out as a window."""
from java.com.codename1.ui import CN, Container, FontImage, Label
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui.plaf import Style, UIManager

_WIDE_MM = 165.0
_COLUMN_MM = 150.0
_DRESSED = ["PlForm", "PlPage", "PlList", "PlPrimary", "PlSecondary", "PlDanger",
            "PlLink", "PlField", "PlFieldHint", "PlRow", "PlRowPicked", "PlRowIcon", "PlRowTitle",
            "PlRowDetail", "PlRowValue", "PlSection", "PlHeading", "PlText", "PlMuted", "PlLabel",
            "PlTitle", "PlError", "PlNotice", "PlPanel", "PlFact", "PlFactLabel", "PlFactValue",
            "PlFactTotal", "PlSegments", "PlSegment", "PlTile", "PlStat", "PlStatValue",
            "PlStatLabel", "PlChartValue", "PlChartAxis", "PlAmount", "PlBannerIcon",
            "PlBannerTitle", "PlBannerText", "PlAlert", "PlSide", "PlSideItem", "PlSidePicked",
            "PlSideLabel", "PlSideName", "PlSideDetail", "PlPaneBar", "PlPaneTitle", "PlMaster",
            "PlBarButton", "PlHomeBar"]
_DESKTOP = {name: "PlDesk" + name[2:] for name in _DRESSED}


def wide():
    return CN.getDisplayWidth() >= CN.convertToPixels(_WIDE_MM)


def column():
    return CN.convertToPixels(_COLUMN_MM)


def columns(width, millimetres, most):
    fit = width // max(1, CN.convertToPixels(millimetres))
    return max(1, min(most, fit))


def desktopLook():
    return CN.isDesktop() and UIManager.getInstance().isThemeConstant("nativeThemeDefaultsBool", False)


def dress(root):
    """Gives the desktop's styles to what ``root`` holds, when the desktop look is on."""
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
    icon = label.getIcon()
    if not isinstance(icon, FontImage):
        return
    glyph = icon.getText()
    pixels = 0 if icon.getFont() is None else icon.getFont().getPixelSize()
    if glyph is None or len(glyph) != 1 or pixels <= 0:
        return
    FontImage.setMaterialIcon(label, glyph, pixels * 100.0 / CN.convertToPixels(100.0))


def centre(page, margin):
    side = max(margin, (page.getWidth() - column()) // 2)
    style = page.getAllStyles()
    now = page.getUnselectedStyle()
    if now.getPaddingLeftNoRTL() != side or now.getPaddingRightNoRTL() != side:
        style.setPaddingUnitLeft(Style.UNIT_TYPE_PIXELS)
        style.setPaddingUnitRight(Style.UNIT_TYPE_PIXELS)
        style.setPaddingLeft(side)
        style.setPaddingRight(side)


def onChange(form, rebuild):
    """Calls ``rebuild`` when the form crosses between narrow and wide."""
    was = [wide()]

    def resized(e):
        now = wide()
        if now != was[0]:
            was[0] = now
            # After the event: the form is in the middle of being resized.
            CN.callSerially(rebuild)

    form.addSizeChangedListener(resized)
