# Python twin of chart-secondary-axis.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis, NumberAxis
from java.com.codename1.ui.chart.series import BarSeries, LineSeries


def snippet():
    # tag::chart-secondary-axis[]
    chart = (Chart().setTitle("Orders and conversion")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Jan", "Feb", "Mar", "Apr", "May", "Jun")))
    chart.setSecondaryYAxis(NumberAxis(Axis.RIGHT).setTitle("%"))
    chart.getYAxis().setTitle("Orders")
    chart.addSeries(BarSeries("Orders").setData(None, [320, 410, 380, 460, 520, 490]))
    chart.addSeries(LineSeries("Conversion").setMarkers(True)
        .setData(None, [2.1, 2.6, 2.4, 3.0, 3.4, 3.1]).setSecondaryAxis(True))
    # end::chart-secondary-axis[]
