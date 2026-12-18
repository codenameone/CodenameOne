# Python twin of chart-sparkline.
from java.com.codename1.ui import Container, Label
from java.com.codename1.ui.chart import Sparkline
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::chart-sparkline[]
    list = Container(BoxLayout.y())
    names = ["ACME", "Globex", "Initech"]
    types = [Sparkline.LINE, Sparkline.AREA, Sparkline.BARS]
    for i in range(len(names)):
        values = [0.0] * 20
        for k in range(len(values)):
            values[k] = (k * (i + 3) * 17) % 23
        row = Container(BorderLayout())
        row.add(BorderLayout.CENTER, Label(names[i]))
        row.add(BorderLayout.EAST, Sparkline(values).setType(types[i]))
        list.add(row)
    # end::chart-sparkline[]
