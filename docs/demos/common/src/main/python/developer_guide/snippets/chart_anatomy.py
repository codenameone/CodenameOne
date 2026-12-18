# Python twin of chart-anatomy.
from java.com.codename1.ui.chart import Annotation, Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import BarSeries, LineSeries


def snippet():
    # tag::chart-anatomy[]
    chart = (Chart().setTitle("Monthly sales")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Jan", "Feb", "Mar", "Apr", "May", "Jun")))
    chart.getXAxis().setTitle("Month")
    chart.getYAxis().setTitle("Units")
    sales = BarSeries("Sales")
    sales.setData(None, [42, 55, 48, 63, 71, 66])
    chart.addSeries(sales)
    chart.addSeries(LineSeries("Forecast").setMarkers(True).setData(None, [45, 50, 54, 58, 62, 67]))
    chart.addAnnotation(Annotation.valueLine(60, "Target"))
    # end::chart-anatomy[]
