# Python twin of chart-annotations.
from java.com.codename1.ui.chart import Annotation, Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import LineSeries


def snippet():
    # tag::chart-annotations[]
    chart = (Chart().setTitle("Server load")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "0h", "4h", "8h", "12h", "16h", "20h")))
    chart.addSeries(LineSeries("CPU %").setData(None, [22, 18, 55, 78, 64, 35]))
    chart.addAnnotation(Annotation.valueLine(70, "Alert"))
    chart.addAnnotation(Annotation.valueBand(40, 60, "Normal"))
    chart.addAnnotation(Annotation.xBand(2, 3, "Deploy"))
    # end::chart-annotations[]
