# Python twin of chart-waterfall.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import WaterfallSeries


def snippet():
    # tag::chart-waterfall[]
    chart = (Chart().setTitle("Profit")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Start", "Sales", "Returns", "Costs", "Tax", "Net")))
    # each step adds to the running total; the last one is a total bar
    chart.addSeries(WaterfallSeries("P&L").setSteps([500, 220, -60, -180, -90, 0],
        [False, False, False, False, False, True]).setShowValues(True))
    # end::chart-waterfall[]
