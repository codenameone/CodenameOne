# Python twin of grid-renderer.
from java.com.codename1.ui import Graphics
from java.com.codename1.ui.table import GridCell, GridCellRenderer
from java.java.lang import Math, Number


# tag::grid-renderer[]
class ProgressRenderer(GridCellRenderer):
    # Paints a shipped percentage as a bar with the number beside it.
    def paint(self, g, cell, x, y, width, height):
        v = cell.getValue()
        if cell.isGroupRow() or not isinstance(v, Number):
            return
        percent = Math.max(0, Math.min(100, v.intValue()))
        s = cell.getStyle()
        left = x + s.getPaddingLeftNoRTL()
        inner = width - s.getPaddingLeftNoRTL() - s.getPaddingRightNoRTL()
        text = str(percent) + "%"
        textW = s.getFont().stringWidth("100%")
        barW = Math.max(0, inner - textW - height // 4)
        barH = Math.max(2, height // 5)
        barY = y + (height - barH) // 2
        alpha = g.getAlpha()
        g.setColor(s.getFgColor())
        g.setAlpha(alpha // 5)
        g.fillRoundRect(left, barY, barW, barH, barH, barH)
        g.setAlpha(alpha)
        g.setColor(0x2e7d32 if percent == 100 else 0x1e88e5)
        g.fillRoundRect(left, barY, barW * percent // 100, barH, barH, barH)
        g.setColor(s.getFgColor())
        g.setFont(s.getFont())
        g.drawString(text, x + width - s.getPaddingRightNoRTL() - s.getFont().stringWidth(text),
                     y + (height - s.getFont().getHeight()) // 2)

    def getPreferredWidth(self, cell):
        return cell.getStyle().getFont().stringWidth("100%") * 3
# end::grid-renderer[]
