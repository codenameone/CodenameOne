# Python twin of chart-error-bars.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import ErrorBarSeries


def snippet():
    # tag::chart-error-bars[]
    chart = (Chart().setTitle("Test scores")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Group A", "Group B", "Group C", "Group D")))
    # the value, then the low and high end of each interval
    chart.addSeries(ErrorBarSeries("Mean").setIntervals(None,
        [72, 81, 65, 77], [66, 75, 58, 70], [78, 88, 71, 83]))
    # end::chart-error-bars[]
