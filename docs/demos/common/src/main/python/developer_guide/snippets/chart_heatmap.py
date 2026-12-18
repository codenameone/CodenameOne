# Python twin of chart-heatmap.
from java.com.codename1.ui.chart import Chart
from java.com.codename1.ui.chart.axis import Axis, CategoryAxis
from java.com.codename1.ui.chart.series import HeatmapSeries


def snippet():
    # tag::chart-heatmap[]
    visits = [
        [5, 9, 12, 8, 6],
        [22, 30, 28, 35, 25],
        [40, 38, 45, 42, 30],
        [18, 25, 20, 28, 33]
    ]
    chart = (Chart().setTitle("Visits")
        .setXAxis(CategoryAxis(Axis.BOTTOM, "Mon", "Tue", "Wed", "Thu", "Fri"))
        .setYAxis(CategoryAxis(Axis.LEFT, "Night", "Morning", "Noon", "Evening")))
    chart.addSeries(HeatmapSeries("Visits").setMatrix(visits).setShowValues(True))
    # end::chart-heatmap[]
