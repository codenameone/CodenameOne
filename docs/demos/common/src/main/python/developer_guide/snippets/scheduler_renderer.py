# Python twin of scheduler-renderer.
from java.com.codename1.scheduling import ScheduleItem
from java.com.codename1.ui.plaf import UIManager
from java.com.codename1.ui.scheduler import DefaultScheduleItemRenderer


# tag::scheduler-renderer[]
# Draws an event as a card: a pale body with a stripe in the item's
# colour, which deepens under the pointer and when it is selected.
class CardItemRenderer(DefaultScheduleItemRenderer):
    def paintItem(self, g, scheduler, item, x, y, width, height, state):
        if item.getKind() is not ScheduleItem.Kind.EVENT:
            # Working time and blocked time keep the theme's look.
            super().paintItem(g, scheduler, item, x, y, width, height, state)
            return
        color = item.getColor() if item.getColor() >= 0 else 0x0f766e
        lit = (state & (DefaultScheduleItemRenderer.HOVERED
                        | DefaultScheduleItemRenderer.SELECTED
                        | DefaultScheduleItemRenderer.DRAGGED)) != 0
        alpha = g.getAlpha()
        g.setColor(0xffffff)
        g.fillRect(x, y, width, height)
        g.setColor(color)
        g.setAlpha(alpha * (90 if lit else 45) // 255)
        g.fillRect(x, y, width, height)
        g.setAlpha(alpha)
        stripe = min(width, 4)
        g.fillRect(x, y, stripe, height)
        self.paintText(g, scheduler, item,
                       UIManager.getInstance().getComponentStyle("SchedulerItem").getFont(),
                       0x1d1b20, x + stripe, y, width - stripe, height, state)
# end::scheduler-renderer[]
