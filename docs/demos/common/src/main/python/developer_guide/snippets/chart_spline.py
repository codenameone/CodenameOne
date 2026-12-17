# Python twin of chart-spline.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import LineSeries


def snippet():
    # tag::chart-spline[]
    chart = (Chart().setTitle("Temperature")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "6:00", "9:00", "12:00", "15:00", "18:00", "21:00")))
    chart.addSeries(LineSeries("Today").setMode(LineSeries.SPLINE).setData(None, [11, 15, 22, 24, 19, 14]))
    # end::chart-spline[]
