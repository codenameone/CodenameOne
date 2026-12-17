# Java interop: a Python class extending a Codename One Component, on a
# headless Display. Java calls the protected calcPreferredSize through
# getPreferredSize, paints through the Python paint, and the form holds the
# Python object itself. CPython cannot import java.*, so the .out file is
# written by hand -- do not regenerate it.
from java.com.codename1.ui import Component, Form, Image
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout

calls = []


class Meter(Component):
    def __init__(self, fraction):
        super().__init__()
        self.fraction = fraction

    def calcPreferredSize(self):
        calls.append("pref")
        return Dimension(120, 24)

    def paint(self, g):
        calls.append("paint")
        super().paint(g)
        g.setColor(0x2e7d32)
        g.fillRect(0, 0, int(120 * self.fraction), 24)


# Painted before it is added to the form: under a parent that was never laid
# out, paintComponent clips to that parent's zero size and a real port (the
# native run) paints nothing.
m = Meter(0.5)
pref = m.getPreferredSize()
print(pref.getWidth(), pref.getHeight(), "pref" in calls)
img = Image.createImage(120, 24, 0)
m.setWidth(120)
m.setHeight(24)
m.paintComponent(img.getGraphics(), False)
rgb = img.getRGB()
print("paint" in calls, (rgb[10] & 0xffffff) == 0x2e7d32, (rgb[100] & 0xffffff) == 0x2e7d32, len(rgb))
rgb[0] = 0x123456
print(rgb[0], rgb[-1] == rgb[len(rgb) - 1], sum(1 for p in rgb if p & 0xffffff == 0x2e7d32) > 0)
form = Form("Meter", BorderLayout())
form.add(BorderLayout.CENTER, m)
print(form.getContentPane().getComponentAt(0) is m)
print(m.fraction, m.getWidth())
