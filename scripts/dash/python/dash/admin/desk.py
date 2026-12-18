"""The admin console's own look: denser than the game, with labelled fields,
action rows, stat cards, tables and charts."""
from java.com.codename1.charts import ChartComponent
from java.com.codename1.charts.models import XYMultipleSeriesDataset, XYSeries
from java.com.codename1.charts.renderers import XYMultipleSeriesRenderer, XYSeriesRenderer
from java.com.codename1.charts.views import BarChart, LineChart
from java.com.codename1.components import MultiButton, SpanLabel
from java.com.codename1.ui import Button, CN, Component, Container, Display, FontImage, Label, TextArea, TextField
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout, FlowLayout, GridLayout
from java.com.codename1.ui.plaf import Style, UIManager
from java.com.codename1.ui.spinner import Picker

from dash.util import i32

_LABEL_MM = 24.0
_WIDE_LABEL_MM = 34.0


def wide():
    """True where the console has room for a side bar and wide forms."""
    return CN.isDesktop() or CN.isTablet() or CN.getDisplayWidth() > CN.convertToPixels(160)


def page():
    c = Container(BoxLayout.y())
    c.setUIID("DeskPage")
    c.setScrollableY(True)
    return c


def section(title):
    return Label(title, "DeskSection")


def panel():
    c = Container(BoxLayout.y())
    c.setUIID("DeskPanel")
    return c


def help(text):
    l = SpanLabel(text)
    l.setUIID("DeskHelpBox")
    l.setTextUIID("DeskHelp")
    return l


def field(label, input):
    l = Label(label, "DeskLabel")
    l.setPreferredW(CN.convertToPixels(_WIDE_LABEL_MM if wide() else _LABEL_MM))
    c = Container(BorderLayout())
    c.setUIID("DeskFieldRow")
    c.add(BorderLayout.WEST, l).add(BorderLayout.CENTER, input)
    return c


def text(name, value, hint, max_, sink):
    """A one line field that hands every change to ``sink``."""
    t = TextField(value or "", hint, 20, TextArea.ANY)
    t.setUIID("DeskInput")
    t.setName(name)
    t.setMaxSize(max_)
    t.addDataChangedListener(lambda type, index: sink(t.getText()))
    return t


def area(name, value, max_, sink):
    t = TextArea(value or "", 3, 20)
    t.setUIID("DeskInput")
    t.setName(name)
    t.setMaxSize(max_)
    t.setGrowByContent(True)
    t.addDataChangedListener(lambda type, index: sink(t.getText()))
    return t


def number(name, value, sink):
    t = TextField(str(value), "", 6, TextArea.NUMERIC)
    t.setUIID("DeskInput")
    t.setName(name)
    t.setMaxSize(7)

    def changed(type, index):
        s = t.getText().strip()
        try:
            sink(int(s))
        except ValueError:
            pass  # not a number yet; the field keeps what was typed

    t.addDataChangedListener(changed)
    return t


def choice(name, options, selected, sink):
    """A picker of ``options`` that hands the chosen index to ``sink``."""
    p = Picker()
    p.setType(Display.PICKER_TYPE_STRINGS)
    p.setStrings(list(options))
    p.setSelectedString(options[max(0, min(len(options) - 1, selected))])
    p.setUIID("DeskInput")
    p.setName(name)

    def picked(e):
        s = p.getSelectedString()
        for i, o in enumerate(options):
            if o == s:
                sink(i)
                return

    p.addActionListener(picked)
    return p


def _make(text, uiid, name, go):
    b = Button(text, uiid)
    b.setName(name)
    b.addActionListener(go)
    return b


def button(text, name, go):
    return _make(text, "DeskButton", name, go)


def primary(text, name, go):
    return _make(text, "DeskPrimary", name, go)


def danger(text, name, go):
    return _make(text, "DeskDanger", name, go)


def actions(*buttons):
    c = Container(FlowLayout(Component.RIGHT))
    c.setUIID("DeskActions")
    for b in buttons:
        c.add(b)
    return c


def card(name, value, detail):
    c = Container(BoxLayout.y())
    c.setUIID("DeskCard")
    c.setName("stat-" + name)
    c.add(Label(value, "DeskCardValue"))
    c.add(Label(name, "DeskCardName"))
    if detail is not None:
        c.add(Label(detail, "DeskCardDetail"))
    return c


def cards(columns, *cs):
    c = Container(GridLayout(columns))
    for k in cs:
        c.add(k)
    return c


def row(line1, line2, line3):
    b = MultiButton(line1)
    b.setUIID("DeskRow")
    b.setUIIDLine1("DeskRowTitle")
    b.setUIIDLine2("DeskRowDetail")
    b.setUIIDLine3("DeskRowDetail")
    if line2 is not None:
        b.setTextLine2(line2)
    if line3 is not None:
        b.setTextLine3(line3)
    return b


def empty(text):
    return Label(text, "DeskEmpty")


def tableRow(header, *cells):
    c = Container(GridLayout(1, len(cells)))
    c.setUIID("DeskTableHeader" if header else "DeskTableRow")
    for cell in cells:
        c.add(Label(cell, "DeskTableHead" if header else "DeskCell"))
    return c


def line(name, series, values, labels):
    """A line chart of one or more series over the day ``labels``."""
    if len(labels) == 0:
        return _named(name, empty("No data yet."))
    data = XYMultipleSeriesDataset()
    r = _renderer()
    colors = _colors()
    most = 1.0
    for s, title in enumerate(series):
        xy = XYSeries(title)
        for i, v in enumerate(values[s]):
            xy.add(float(i), float(v))
            most = max(most, float(v))
        data.addSeries(xy)
        ln = XYSeriesRenderer()
        ln.setColor(colors[s % len(colors)])
        ln.setLineWidth(float(CN.convertToPixels(0.5)))
        r.addSeriesRenderer(ln)
    _axis(r, labels, most)
    r.setShowLegend(False)
    chart = _wrap(name, ChartComponent(LineChart(data, r)))
    if len(series) < 2:
        return chart
    legend = Container(FlowLayout(Component.CENTER))
    for s, title in enumerate(series):
        dot = Style(UIManager.getInstance().getComponentStyle("DeskHelp"))
        dot.setFgColor(colors[s % len(colors)])
        legend.add(Label(title, FontImage.createMaterial(FontImage.MATERIAL_CIRCLE, dot, 2.0), "DeskHelp"))
    return BoxLayout.encloseY(chart, legend)


def bars(name, labels, values):
    if len(values) == 0:
        return _named(name, empty("No data yet."))
    data = XYMultipleSeriesDataset()
    r = _renderer()
    xy = XYSeries(name)
    most = 1.0
    for i, v in enumerate(values):
        xy.add(float(i), float(v))
        most = max(most, float(v))
    data.addSeries(xy)
    bar = XYSeriesRenderer()
    bar.setColor(_colors()[0])
    bar.setDisplayChartValues(True)
    bar.setChartValuesTextSize(float(CN.convertToPixels(2.4)))
    r.addSeriesRenderer(bar)
    r.setBarSpacing(0.4)
    _axis(r, list(labels), most)
    r.setXAxisMin(-0.6)
    r.setXAxisMax(len(values) - 0.4)
    r.setShowLegend(False)
    return _wrap(name, ChartComponent(BarChart(data, r, BarChart.Type.DEFAULT)))


def _named(name, c):
    c.setName(name)
    return c


def _opaque(rgb):
    return i32(0xff000000 | rgb)


def _renderer():
    m = UIManager.getInstance()
    pg = m.getComponentStyle("DeskChart")
    grid = _opaque(m.getComponentStyle("DeskChartGrid").getFgColor())
    text = _opaque(pg.getFgColor())
    r = XYMultipleSeriesRenderer()
    r.setApplyBackgroundColor(True)
    r.setBackgroundColor(_opaque(pg.getBgColor()))
    r.setMarginsColor(_opaque(pg.getBgColor()))
    r.setAxesColor(grid)
    r.setGridColor(grid)
    r.setLabelsColor(text)
    r.setXLabelsColor(text)
    r.setYLabelsColor(0, text)
    r.setShowGrid(True)
    r.setLabelsTextSize(float(CN.convertToPixels(2.4)))
    r.setLegendTextSize(float(CN.convertToPixels(2.4)))
    mm = CN.convertToPixels(3)
    r.setMargins([mm, mm * 2, mm * 2, mm])
    r.setPanEnabled(False, False)
    r.setZoomEnabled(False, False)
    r.setYLabelsAlign(Component.RIGHT)
    r.setYLabelsPadding(float(CN.convertToPixels(1)))
    return r


def _axis(r, labels, most):
    r.setXLabels(0)
    longest = 1
    for l in labels:
        longest = max(longest, len(l))
    labelPx = longest * 0.6 * CN.convertToPixels(2.4) + CN.convertToPixels(3)
    fit = max(2, min(7, int(CN.getDisplayWidth() * 0.6 / labelPx)))
    every = max(1, (len(labels) + fit - 1) // fit)
    for i in range(0, len(labels), every):
        r.addXTextLabel(float(i), labels[i])
    r.setYAxisMin(0.0)
    r.setYAxisMax(most * 1.15)
    r.setYLabels(5)


def _colors():
    m = UIManager.getInstance()
    return [_opaque(m.getComponentStyle(u).getFgColor()) for u in ("DeskChartA", "DeskChartB", "DeskChartC")]


class _ChartBox(Container):
    """Charts have no natural size of their own; this gives them one."""

    def __init__(self):
        super().__init__(BorderLayout())

    def calcPreferredSize(self):
        return Dimension(CN.convertToPixels(60), CN.convertToPixels(45))


def _wrap(name, chart):
    chart.setName(name)
    chart.setUIID("DeskChart")
    c = _ChartBox()
    c.setUIID("DeskChartBox")
    c.add(BorderLayout.CENTER, chart)
    return c
