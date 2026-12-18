# Python twin of centerLayout.
from java.com.codename1.ui import Component, Form, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import Layout
from java.com.codename1.ui.plaf import Style


# tag::centerLayout[]
class CenterLayout(Layout):
    def layoutContainer(self, parent):
        components = parent.getComponentCount()
        parentStyle = parent.getStyle()
        centerPos = parent.getLayoutWidth() // 2 + parentStyle.getMargin(Component.LEFT)
        y = parentStyle.getMargin(Component.TOP)
        rtl = parent.isRTL()
        for i in range(components):
            current = parent.getComponentAt(i)
            d = current.getPreferredSize()
            currentStyle = current.getStyle()
            marginRight = currentStyle.getMarginRight(rtl)
            marginLeft = currentStyle.getMarginLeft(rtl)
            marginTop = currentStyle.getMarginTop()
            marginBottom = currentStyle.getMarginBottom()
            current.setSize(d)
            actualWidth = d.getWidth() + marginLeft + marginRight
            current.setX(centerPos - actualWidth // 2 + marginLeft)
            y += marginTop
            current.setY(y)
            y += d.getHeight() + marginBottom

    def getPreferredSize(self, parent):
        components = parent.getComponentCount()
        parentStyle = parent.getStyle()
        height = parentStyle.getMargin(Component.TOP) + parentStyle.getMargin(Component.BOTTOM)
        marginX = parentStyle.getMargin(Component.RIGHT) + parentStyle.getMargin(Component.LEFT)
        width = marginX
        for i in range(components):
            current = parent.getComponentAt(i)
            d = current.getPreferredSize()
            currentStyle = current.getStyle()
            width = max(d.getWidth() + marginX + currentStyle.getMargin(Component.RIGHT)
                        + currentStyle.getMargin(Component.LEFT), width)
            height += (currentStyle.getMargin(Component.TOP) + d.getHeight()
                       + currentStyle.getMargin(Component.BOTTOM))
        return Dimension(width, height)


class CenterLayoutDemo:
    @staticmethod
    def createForm():
        hi = Form("Center Layout", CenterLayout())
        for i in range(1, 10):
            l = Label("Label: " + str(i))
            l.getUnselectedStyle().setMarginUnit(Style.UNIT_TYPE_DIPS)
            l.getUnselectedStyle().setMarginLeft(i * 4)
            l.getUnselectedStyle().setMarginRight(0)
            hi.add(l)
        hi.add(Label("Really Wide Label Text!!!"))
        return hi

    def show(self):
        CenterLayoutDemo.createForm().show()
# end::centerLayout[]
