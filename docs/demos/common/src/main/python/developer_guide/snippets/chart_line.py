# Python twin of chart-line.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import LineSeries


def snippet():
    # tag::chart-line[]
    chart = (Chart().setTitle("Daily visits")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")))
    chart.addSeries(LineSeries("Web").setMarkers(True).setData(None, [120, 190, 150, 240, 210, 90, 70]))
    chart.addSeries(LineSeries("App").setMarkers(True).setData(None, [80, 110, 140, 130, 170, 160, 150]))
    # end::chart-line[]
