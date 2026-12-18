# Python twin of chart-horizontal-bars.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BarSeries


def snippet():
    # tag::chart-horizontal-bars[]
    chart = (Chart().setTitle("Developers")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Java", "Kotlin", "Swift", "Dart", "C#")))
    chart.setRotated(True)
    chart.addSeries(BarSeries("Thousands").setData(None, [82, 47, 39, 21, 33]))
    # end::chart-horizontal-bars[]
