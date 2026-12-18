# Python twin of graphics-java-076.
from java.com.codename1.charts import ChartComponent
from java.com.codename1.charts.models import XYMultipleSeriesDataset, XYSeries
from java.com.codename1.charts.renderers import XYMultipleSeriesRenderer, XYSeriesRenderer
from java.com.codename1.charts.views import BarChart
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::graphics-java-076[]
    seriesRenderer = XYSeriesRenderer()
    seriesRenderer.setColor(0xff0000)

    renderer = XYMultipleSeriesRenderer()
    renderer.addSeriesRenderer(seriesRenderer)

    series = XYSeries("Sales")
    series.add(1, 42)
    series.add(2, 57)

    dataset = XYMultipleSeriesDataset()
    dataset.addSeries(series)

    chart = BarChart(dataset, renderer, BarChart.Type.DEFAULT)
    form = Form(BorderLayout())
    form.add(BorderLayout.CENTER, ChartComponent(chart))
    form.show()
    # end::graphics-java-076[]
