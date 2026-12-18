# Python twin of chart-step.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import LineSeries


def snippet():
    # tag::chart-step[]
    chart = (Chart().setTitle("Plan price")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "2021", "2022", "2023", "2024", "2025")))
    chart.addSeries(LineSeries("Price").setMode(LineSeries.STEP).setData(None, [9, 9, 12, 12, 15]))
    # end::chart-step[]
