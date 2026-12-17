# Python twin of chart-range-bars.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import RangeBarSeries


def snippet():
    # tag::chart-range-bars[]
    chart = (Chart().setTitle("Temperature range")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Mon", "Tue", "Wed", "Thu", "Fri")))
    chart.addSeries(RangeBarSeries("Low to high").setRanges(None,
        [8, 10, 7, 12, 9], [17, 21, 15, 24, 19]))
    # end::chart-range-bars[]
