# Python twin of bubbleTransition.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, Dialog, Form, Graphics
from java.com.codename1.ui.animations import BubbleTransition
from java.com.codename1.ui.geom import Rectangle
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.plaf import Border


def snippet():
    # tag::bubbleTransition[]
    hi = Form("Bubble")
    showBubble = Button("+")
    showBubble.setName("BubbleButton")
    buttonStyle = showBubble.getAllStyles()
    buttonStyle.setBorder(Border.createEmpty())
    buttonStyle.setFgColor(0xffffff)

    def bubble(g: Graphics, rect: Rectangle):
        g.setColor(0xff)
        actualWidth: int = rect.getWidth()
        actualHeight: int = rect.getHeight()
        xPos: int
        yPos: int
        size: int
        if actualWidth > actualHeight:
            yPos = rect.getY()
            xPos = rect.getX() + (actualWidth - actualHeight) // 2
            size = actualHeight
        else:
            yPos = rect.getY() + (actualHeight - actualWidth) // 2
            xPos = rect.getX()
            size = actualWidth
        g.setAntiAliased(True)
        g.fillArc(xPos, yPos, size, size, 0, 360)

    buttonStyle.setBgPainter(bubble)
    hi.add(showBubble)
    hi.setTintColor(0)

    def openBubble(e):
        dlg = Dialog("Bubbled")
        dlg.setLayout(BorderLayout())
        sl = SpanLabel("This dialog should appear with a bubble transition from the button", "DialogBody")
        sl.getTextUnselectedStyle().setFgColor(0xffffff)
        dlg.add(BorderLayout.CENTER, sl)
        dlg.setTransitionInAnimator(BubbleTransition(500, "BubbleButton"))
        dlg.setTransitionOutAnimator(BubbleTransition(500, "BubbleButton"))
        dlg.setDisposeWhenPointerOutOfBounds(True)
        dlg.getTitleStyle().setFgColor(0xffffff)

        dlgStyle = dlg.getDialogStyle()
        dlgStyle.setBorder(Border.createEmpty())
        dlgStyle.setBgColor(0xff)
        dlgStyle.setBgTransparency(0xff)
        dlg.showPacked(BorderLayout.NORTH, True)

    showBubble.addActionListener(openBubble)

    hi.show()
    # end::bubbleTransition[]
