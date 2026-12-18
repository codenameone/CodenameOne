# Python twin of chart-log-axis.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis, LogAxis
from java.com.codename1.ui.chart.series import LineSeries


def snippet():
    # tag::chart-log-axis[]
    chart = (Chart().setTitle("Users")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "2019", "2020", "2021", "2022", "2023", "2024", "2025"))
        .setYAxis(LogAxis(Axis.LEFT)))
    chart.addSeries(LineSeries("Users").setMarkers(True)
        .setData(None, [40, 300, 2500, 18000, 90000, 600000, 2400000]))
    # end::chart-log-axis[]
