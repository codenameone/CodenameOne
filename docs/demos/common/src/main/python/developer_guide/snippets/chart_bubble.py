# Python twin of chart-bubble.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.series import ScatterSeries


def snippet():
    # tag::chart-bubble[]
    chart = Chart().setTitle("Markets")
    chart.getXAxis().setTitle("Growth %")
    chart.getYAxis().setTitle("Margin %")
    # the third array is each bubble's size
    chart.addSeries(ScatterSeries("Regions").setData(
        [2, 4, 6, 8, 10],
        [12, 18, 9, 15, 22],
        [30, 90, 45, 120, 20]))
    # end::chart-bubble[]
