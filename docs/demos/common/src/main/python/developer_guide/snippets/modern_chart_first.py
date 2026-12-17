# Python twin of modern-chart-first.
from java.com.codename1.ui import Form
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BarSeries, LineSeries
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::modern-chart-first[]
    form = Form("Revenue", BorderLayout())
    chart = (Chart()
        .setTitle("Revenue")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Q1", "Q2", "Q3", "Q4")))
    chart.addSeries(BarSeries("2025").setData(None, [120, 180, 150, 210]))
    chart.addSeries(LineSeries("Target").setDashed(True).setData(None, [140, 160, 170, 190]))
    form.add(BorderLayout.CENTER, chart)
    # end::modern-chart-first[]
