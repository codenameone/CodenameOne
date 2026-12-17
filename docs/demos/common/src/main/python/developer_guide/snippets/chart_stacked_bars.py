# Python twin of chart-stacked-bars.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BarSeries


def snippet():
    # tag::chart-stacked-bars[]
    chart = (Chart().setTitle("Sales by channel")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Q1", "Q2", "Q3", "Q4")))
    chart.addSeries(BarSeries("Online").setStackGroup("sales").setData(None, [60, 80, 75, 110]))
    chart.addSeries(BarSeries("Stores").setStackGroup("sales").setData(None, [50, 45, 60, 70]))
    # end::chart-stacked-bars[]
