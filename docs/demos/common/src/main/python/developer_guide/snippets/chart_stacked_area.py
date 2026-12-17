# Python twin of chart-stacked-area.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import LineSeries


def snippet():
    # tag::chart-stacked-area[]
    chart = (Chart().setTitle("Traffic by source")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Mon", "Tue", "Wed", "Thu", "Fri")))
    chart.addSeries(LineSeries("Search").setFilled(True).setStackGroup("traffic")
        .setData(None, [40, 52, 48, 60, 58]))
    chart.addSeries(LineSeries("Social").setFilled(True).setStackGroup("traffic")
        .setData(None, [20, 25, 32, 28, 36]))
    chart.addSeries(LineSeries("Direct").setFilled(True).setStackGroup("traffic")
        .setData(None, [15, 14, 18, 20, 22]))
    # end::chart-stacked-area[]
