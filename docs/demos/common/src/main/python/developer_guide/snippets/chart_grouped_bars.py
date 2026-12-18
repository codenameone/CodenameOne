# Python twin of chart-grouped-bars.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BarSeries


def snippet():
    # tag::chart-grouped-bars[]
    chart = (Chart().setTitle("Revenue")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Q1", "Q2", "Q3", "Q4")))
    chart.addSeries(BarSeries("2024").setData(None, [120, 150, 140, 190]))
    chart.addSeries(BarSeries("2025").setData(None, [135, 170, 165, 230]))
    # end::chart-grouped-bars[]
