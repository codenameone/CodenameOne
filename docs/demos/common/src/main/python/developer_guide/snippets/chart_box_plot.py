# Python twin of chart-box-plot.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BoxPlotSeries


def snippet():
    # tag::chart-box-plot[]
    chart = (Chart().setTitle("Response time (ms)")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Mon", "Tue", "Wed", "Thu")))
    latency = BoxPlotSeries("Latency")
    # x, minimum, lower quartile, median, upper quartile, maximum
    latency.addBox(0, 10, 20, 28, 35, 50)
    latency.addBox(1, 12, 24, 31, 40, 62)
    latency.addBox(2, 9, 18, 25, 31, 44)
    latency.addBox(3, 14, 27, 36, 45, 70)
    chart.addSeries(latency)
    # end::chart-box-plot[]
