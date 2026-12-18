"""The charts: a balance line, money in and out, bars, candles and the
allocation donut. Their colours come from the theme (the BnChart* styles),
so they follow light and dark."""
import math

from java.com.codename1.charts import ChartComponent
from java.com.codename1.charts.models import (MultipleCategorySeries, RangeCategorySeries,
                                              XYMultipleSeriesDataset, XYSeries)
from java.com.codename1.charts.renderers import (DefaultRenderer, SimpleSeriesRenderer,
                                                 XYMultipleSeriesRenderer, XYSeriesRenderer)
from java.com.codename1.charts.util import NumberFormat
from java.com.codename1.charts.views import BarChart, DoughnutChart, LineChart, RangeBarChart
from java.com.codename1.l10n import SimpleDateFormat
from java.com.codename1.ui import CN, Component, Container, Label
from java.com.codename1.ui.geom import Dimension
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.plaf import UIManager
from java.java.util import Date

from bastion.ui import lang

HEIGHT_MM = 34.0


def _argb(rgb):
    """An opaque colour as the signed int a renderer takes."""
    value = 0xff000000 | (rgb & 0xffffff)
    return value - (1 << 32)


def _faint(argb):
    return (argb & 0x00ffffff) | 0x33000000


class _Compact(NumberFormat):
    def __init__(self, prefix):
        super().__init__()
        self.prefix = prefix

    def format(self, *args):
        value = args[0]
        if self.prefix == "":
            return compact(value)
        return "-" + self.prefix + compact(-value) if value < 0 else self.prefix + compact(value)


def compact(value):
    size = abs(value)
    if size >= 1000000:
        return _trim(value / 1000000) + "M"
    if size >= 1000:
        return _trim(value / 1000) + "k"
    if size >= 100 or value == math.floor(value):
        return str(int(math.floor(value + 0.5)))
    if size >= 1 or size == 0:
        return _trim(value)
    scale = 1.0
    while size * scale < 10:
        scale *= 10
    return str(math.floor(value * scale + 0.5) / scale)


def _trim(value):
    tenths = int(math.floor(value * 10 + 0.5))
    whole = int(tenths / 10)
    rest = abs(tenths) % 10
    if rest == 0:
        return str(whole)
    return ("-" if tenths < 0 and whole == 0 else "") + str(whole) + "." + str(rest)


def color(uiid):
    return _argb(UIManager.getInstance().getComponentStyle(uiid).getFgColor())


def _text():
    return CN.convertToPixels(2.3)


def _series(values):
    series = XYSeries("")
    for at, value in enumerate(values):
        series.add(float(at), float(value))
    return series


def line(name, days, values, prefix=""):
    data = XYMultipleSeriesDataset()
    data.addSeries(_series(values))
    renderer = _frame()
    one = XYSeriesRenderer()
    brand = color("BnChartLine")
    one.setColor(brand)
    one.setLineWidth(float(CN.convertToPixels(0.5)))
    fill = XYSeriesRenderer.FillOutsideLine(XYSeriesRenderer.FillOutsideLine.Type.BOUNDS_ALL)
    fill.setColor(_faint(brand))
    one.addFillOutsideLine(fill)
    renderer.addSeriesRenderer(one)
    _dayLabels(renderer, days)
    _range(renderer, values, values, False)
    _money(renderer, prefix)
    return _box(name, ChartComponent(LineChart(data, renderer)))


def inOut(name, days, ins, outs):
    data = XYMultipleSeriesDataset()
    inSeries = XYSeries(lang.tr("Money in"))
    outSeries = XYSeries(lang.tr("Money out"))
    for at in range(len(days)):
        inSeries.add(float(at), float(ins[at]))
        outSeries.add(float(at), float(outs[at]))
    data.addSeries(inSeries)
    data.addSeries(outSeries)
    renderer = _frame()
    renderer.addSeriesRenderer(_bar("BnChartIn"))
    renderer.addSeriesRenderer(_bar("BnChartOut"))
    renderer.setBarSpacing(0.35)
    _dayLabels(renderer, days)
    _range(renderer, ins, outs, True)
    box = _box(name, ChartComponent(BarChart(data, renderer, BarChart.Type.DEFAULT)))
    box.add(BorderLayout.NORTH, legend(("Money in", "Money out"), ("BnChartIn", "BnChartOut")))
    return box


def bars(name, days, values, uiid, prefix="", scale=0.6):
    data = XYMultipleSeriesDataset()
    data.addSeries(_series(values))
    renderer = _frame()
    renderer.addSeriesRenderer(_bar(uiid))
    renderer.setBarSpacing(0.25)
    _dayLabels(renderer, days)
    _range(renderer, values, values, True)
    _money(renderer, prefix)
    return _box(name, ChartComponent(BarChart(data, renderer, BarChart.Type.DEFAULT)), scale)


def candles(name, starts, opens, highs, lows, closes):
    span = RangeCategorySeries("range")
    up = RangeCategorySeries("up")
    down = RangeCategorySeries("down")
    for at in range(len(opens)):
        span.add(float(lows[at]), float(highs[at]))
        rising = closes[at] >= opens[at]
        top = max(opens[at], closes[at])
        bottom = min(opens[at], closes[at])
        if top - bottom < (highs[at] - lows[at]) / 50:
            top = bottom + max((highs[at] - lows[at]) / 50, 1e-9)
        if rising:
            up.add(float(bottom), float(top))
            down.add(float(bottom), float(bottom))
        else:
            up.add(float(bottom), float(bottom))
            down.add(float(bottom), float(top))
    data = XYMultipleSeriesDataset()
    data.addSeries(span.toXYSeries())
    data.addSeries(up.toXYSeries())
    data.addSeries(down.toXYSeries())
    renderer = _frame()
    renderer.addSeriesRenderer(_bar("BnChartText"))
    renderer.addSeriesRenderer(_bar("BnChartIn"))
    renderer.addSeriesRenderer(_bar("BnChartOut"))
    renderer.setBarSpacing(0.3)
    renderer.setXAxisMin(0.5)
    renderer.setXAxisMax(len(opens) + 0.5)
    _hourLabels(renderer, starts)
    _range(renderer, lows, highs, False)
    return _box(name, ChartComponent(RangeBarChart(data, renderer, BarChart.Type.STACKED)))


def donut(name, labels, values, shares):
    series = MultipleCategorySeries("")
    series.add("", list(labels), [float(v) for v in values])
    renderer = DefaultRenderer()
    uiids = ["BnChartSlice" + str(at % 5 + 1) for at in range(len(labels))]
    for uiid in uiids:
        slice_ = SimpleSeriesRenderer()
        slice_.setColor(color(uiid))
        renderer.addSeriesRenderer(slice_)
    renderer.setShowLabels(False)
    renderer.setShowLegend(False)
    renderer.setPanEnabled(False)
    renderer.setZoomEnabled(False)
    renderer.setInScroll(True)
    renderer.setBackgroundColor(0)
    renderer.setApplyBackgroundColor(False)
    renderer.setMargins([0, 0, 0, 0])
    chart = ChartComponent(DoughnutChart(series, renderer))
    chart.setFocusable(False)
    chart.setName(name)
    size = CN.convertToPixels(26.0)
    chart.setPreferredSize(Dimension(size, size))
    chart.setUIID("BnChart")
    key = Container(BoxLayout.y())
    for at in range(len(labels)):
        row = Container(BorderLayout())
        row.add(BorderLayout.WEST, _swatch(uiids[at]))
        row.add(BorderLayout.CENTER, Label(labels[at], "BnLegend"))
        row.add(BorderLayout.EAST, Label(shares[at], "BnLegendValue"))
        key.add(row)
    box = Container(BorderLayout(), "BnChartBox")
    box.add(BorderLayout.WEST, chart)
    box.add(BorderLayout.CENTER, key)
    return box


def _swatch(uiid):
    swatch = Label(" ", "BnSwatch")
    swatch.getAllStyles().setBgColor(color(uiid) & 0xffffff)
    swatch.getAllStyles().setBgTransparency(255)
    return swatch


def legend(labels, uiids):
    row = Container(BoxLayout.x())
    for at in range(len(labels)):
        row.add(_swatch(uiids[at]))
        row.add(Label(lang.tr(labels[at]), "BnLegend"))
    return row


def _bar(uiid):
    one = XYSeriesRenderer()
    one.setColor(color(uiid))
    return one


def _money(renderer, prefix):
    if prefix is None or len(prefix) == 0:
        return
    renderer.setYLabelFormat(_Compact(prefix), 0)


def _frame():
    renderer = XYMultipleSeriesRenderer()
    grid = color("BnChartGrid")
    label = color("BnChartText")
    renderer.setAxesColor(grid)
    renderer.setGridColor(grid)
    renderer.setShowGridY(True)
    renderer.setShowGridX(False)
    renderer.setLabelsColor(label)
    renderer.setXLabelsColor(label)
    renderer.setYLabelsColor(0, label)
    renderer.setLabelsTextSize(float(_text()))
    renderer.setShowLegend(False)
    renderer.setPanEnabled(False, False)
    renderer.setZoomEnabled(False, False)
    renderer.setInScroll(True)
    paper = _argb(UIManager.getInstance().getComponentStyle("BnChartBox").getBgColor())
    renderer.setApplyBackgroundColor(True)
    renderer.setBackgroundColor(paper)
    renderer.setMarginsColor(paper)
    renderer.setXLabels(0)
    renderer.setYLabels(4)
    renderer.setYLabelsAlign(Component.RIGHT)
    renderer.setYLabelsPadding(float(CN.convertToPixels(1.0)))
    m = CN.convertToPixels(1.0)
    renderer.setAxisTitleTextSize(0.0)
    renderer.setMargins([m * 2, CN.convertToPixels(11.0), 0, m * 5])
    renderer.setPointSize(0.0)
    renderer.setYLabelFormat(_Compact(""), 0)
    return renderer


def _range(renderer, a, b, fromZero):
    if len(a) == 0:
        lo, hi = 0.0, 1.0
    else:
        lo = min(min(a), min(b))
        hi = max(max(a), max(b))
    if fromZero or (lo > 0 and lo < (hi - lo) / 3):
        lo = min(0, lo)
    pad = max((hi - lo) * 0.08, abs(hi) * 0.01 + 1e-9)
    renderer.setYAxisMin(0.0 if fromZero and lo >= 0 else float(lo - pad))
    renderer.setYAxisMax(float(hi + pad))


def _dayLabels(renderer, days):
    if len(days) == 0:
        return
    fmt = SimpleDateFormat("MMM d")
    for at in (0, len(days) // 2, len(days) - 1):
        renderer.addTextLabel(float(at), fmt.format(Date(days[at])))
    renderer.setXAxisMin(-0.5)
    renderer.setXAxisMax(len(days) - 0.5)


def _hourLabels(renderer, starts):
    if len(starts) == 0:
        return
    fmt = SimpleDateFormat("HH:mm")
    for at in (0, len(starts) // 2, len(starts) - 1):
        renderer.addTextLabel(float(at + 1), fmt.format(Date(starts[at])))


def _box(name, chart, scale=1.0):
    chart.setName(name)
    chart.setFocusable(False)
    chart.setUIID("BnChart")
    chart.setPreferredH(CN.convertToPixels(HEIGHT_MM * scale))
    box = Container(BorderLayout(), "BnChartBox")
    box.setRTL(False)
    chart.setRTL(False)
    box.add(BorderLayout.CENTER, chart)
    return box
