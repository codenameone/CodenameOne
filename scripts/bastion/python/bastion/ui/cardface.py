"""A card drawn the shape of a real one: the brand, the chip, the masked
number, the holder and the expiry, frosted over when the card is frozen."""
import math

from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import CN, Component, Font, FontImage
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.plaf import UIManager
from java.java.lang import System
from java.java.util import Date

from bastion.ui import lang

ASPECT = 85.60 / 53.98
_MAX_WIDTH_MM = 95.0
_DOT = "•"
_ELLIPSIS = "…"


def _round(value):
    return int(math.floor(value + 0.5))


def expiryOf(issuedAt):
    at = System.currentTimeMillis() if issuedAt <= 0 else issuedAt
    return SimpleDateFormat("MM/yy").format(Date(at + 3 * 365 * 24 * 3600 * 1000))


def maskedNumber(last4):
    group = _DOT * 4
    return group + " " + group + " " + group + " " + ("" if last4 is None else last4)


class CardFace(Component):
    def __init__(self, last4, holder, expiry, frozen):
        super().__init__()
        self.last4 = last4
        self.holder = holder
        self.expiry = expiry
        self.frozen = frozen
        self.setUIID("BnCardFace")
        self.setFocusable(False)

    def calcPreferredSize(self):
        room = CN.getDisplayWidth() - CN.convertToPixels(8.0)
        parent = self.getParent()
        if parent is not None and parent.getWidth() > 0:
            room = parent.getWidth() - parent.getStyle().getHorizontalPadding()
        width = min(room, CN.convertToPixels(_MAX_WIDTH_MM))
        return Dimension(width, _round(width / ASPECT))

    def paint(self, g):
        w = min(self.getWidth(), _round(self.getHeight() * ASPECT))
        h = _round(w / ASPECT)
        x = self.getX() + (self.getWidth() - w) // 2
        y = self.getY()
        anti = g.isAntiAliased()
        g.setAntiAliased(True)
        radius = max(4, w // 22)
        start = _color("BnCardFaceFrozen" if self.frozen else "BnCardFace")
        end = _color("BnCardFaceFrozenEnd" if self.frozen else "BnCardFaceEnd")
        for row in range(h):
            inset = 0
            if row < radius:
                dy = radius - row
            elif row >= h - radius:
                dy = row - (h - radius - 1)
            else:
                dy = 0
            if dy > 0:
                inset = radius - _round(math.sqrt(radius * radius - dy * dy))
            left = _mix(start, end, row / h * 0.6)
            right = _mix(start, end, 0.4 + row / h * 0.6)
            span = w - 2 * inset
            if span > 0:
                g.fillLinearGradient(left, right, x + inset, y + row, span, 1, True)
        pad = _round(w * 0.07)
        styles = UIManager.getInstance()
        brand = styles.getComponentStyle("BnCardBrand")
        brandFont = brand.getFont()
        g.setColor(brand.getFgColor())
        icon = FontImage.getMaterialDesignFont().derive(float(brandFont.getHeight()), Font.STYLE_PLAIN)
        g.setFont(icon)
        g.drawString(str(FontImage.MATERIAL_SHIELD), x + pad, y + pad)
        iconWidth = icon.charWidth(FontImage.MATERIAL_SHIELD)
        g.setFont(brandFont)
        g.drawString("Bastion", x + pad + iconWidth + pad // 4, y + pad)
        caption = styles.getComponentStyle("BnCardCaption")
        captionFont = caption.getFont()
        g.setFont(captionFont)
        g.setColor(caption.getFgColor())
        kind = lang.tr("Virtual debit")
        g.drawString(kind, x + w - pad - captionFont.stringWidth(kind),
                     y + pad + (brandFont.getHeight() - captionFont.getHeight()) // 2)
        chipW = _round(w * 0.13)
        chipH = _round(chipW * 0.76)
        chipX = x + pad
        chipY = y + _round(h * 0.34)
        chip = _color("BnCardChip")
        g.setColor(chip)
        g.fillRoundRect(chipX, chipY, chipW, chipH, chipH // 3, chipH // 3)
        g.setColor(_mix(chip, 0x000000, 0.35))
        g.drawRoundRect(chipX, chipY, chipW, chipH, chipH // 3, chipH // 3)
        g.drawLine(chipX + chipW // 3, chipY, chipX + chipW // 3, chipY + chipH)
        g.drawLine(chipX + 2 * chipW // 3, chipY, chipX + 2 * chipW // 3, chipY + chipH)
        g.drawLine(chipX, chipY + chipH // 2, chipX + chipW // 3, chipY + chipH // 2)
        g.drawLine(chipX + 2 * chipW // 3, chipY + chipH // 2, chipX + chipW, chipY + chipH // 2)
        g.setFont(FontImage.getMaterialDesignFont().derive(float(chipH), Font.STYLE_PLAIN))
        g.setColor(caption.getFgColor())
        g.drawString(str(FontImage.MATERIAL_CONTACTLESS), chipX + chipW + pad // 2, chipY)
        number = styles.getComponentStyle("BnCardNumber")
        g.setFont(number.getFont())
        g.setColor(number.getFgColor())
        g.drawString(maskedNumber(self.last4), x + pad, chipY + chipH + _round(h * 0.07))
        name = styles.getComponentStyle("BnCardName")
        nameFont = name.getFont()
        bottom = y + h - pad
        valueY = bottom - nameFont.getHeight()
        captionY = valueY - captionFont.getHeight()
        expires = lang.tr("Expires")
        expiryWidth = max(nameFont.stringWidth(self.expiry), captionFont.stringWidth(expires))
        expiryX = x + w - pad - expiryWidth
        g.setFont(captionFont)
        g.setColor(caption.getFgColor())
        g.drawString(lang.tr("Cardholder"), x + pad, captionY)
        g.drawString(expires, expiryX, captionY)
        g.setFont(nameFont)
        g.setColor(name.getFgColor())
        g.drawString(_fit(self.holder, nameFont, expiryX - x - 2 * pad), x + pad, valueY)
        g.drawString(self.expiry, expiryX, valueY)
        if self.frozen:
            alpha = g.getAlpha()
            g.setColor(0xffffff)
            g.setAlpha(70)
            g.fillRoundRect(x, y, w, h, 2 * radius, 2 * radius)
            g.setAlpha(alpha)
            label = lang.tr("Frozen")
            mark = FontImage.getMaterialDesignFont().derive(float(h // 4), Font.STYLE_PLAIN)
            markW = mark.charWidth(FontImage.MATERIAL_AC_UNIT)
            labelW = brandFont.stringWidth(label)
            total = markW + pad // 3 + labelW
            left = x + (w - total) // 2
            middle = y + h // 2
            g.setColor(0xffffff)
            g.setFont(mark)
            g.drawString(str(FontImage.MATERIAL_AC_UNIT), left, middle - mark.getHeight() // 2)
            g.setFont(brandFont)
            g.drawString(label, left + markW + pad // 3, middle - brandFont.getHeight() // 2)
        g.setAntiAliased(anti)


def _fit(text, font, width):
    if text is None:
        return ""
    if font.stringWidth(text) <= width:
        return text
    cut = text
    while len(cut) > 1 and font.stringWidth(cut + _ELLIPSIS) > width:
        cut = cut[:-1]
    return cut + _ELLIPSIS


def _color(uiid):
    return UIManager.getInstance().getComponentStyle(uiid).getFgColor()


def _mix(a, b, t):
    u = max(0.0, min(1.0, t))
    r = _round(((a >> 16) & 0xff) * (1 - u) + ((b >> 16) & 0xff) * u)
    gr = _round(((a >> 8) & 0xff) * (1 - u) + ((b >> 8) & 0xff) * u)
    bl = _round((a & 0xff) * (1 - u) + (b & 0xff) * u)
    return (r << 16) | (gr << 8) | bl
