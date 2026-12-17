# Python twin of the-components-of-codename-one-java-213.
from java.com.codename1.charts import ChartComponent
from java.com.codename1.charts.models import CategorySeries
from java.com.codename1.charts.renderers import DefaultRenderer, SimpleSeriesRenderer
from java.com.codename1.charts.util import ColorUtil
from java.com.codename1.charts.views import PieChart
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-213[]
    # Creates a renderer for the specified colors.
    def buildCategoryRenderer(colors):
        renderer = DefaultRenderer()
        renderer.setLabelsTextSize(15)
        renderer.setLegendTextSize(15)
        renderer.setMargins([20, 30, 15, 0])
        for color in colors:
            r = SimpleSeriesRenderer()
            r.setColor(color)
            renderer.addSeriesRenderer(r)
        return renderer

    # Builds a category series using the provided values: the series title and the values.
    def buildCategoryDataset(title, values):
        series = CategorySeries(title)
        k = 0
        for value in values:
            k += 1
            series.add("Project " + str(k), value)

        return series

    def createPieChartForm():
        # Generate the values
        values = [12, 14, 11, 10, 19]

        # Set up the renderer
        colors = [ColorUtil.BLUE, ColorUtil.GREEN, ColorUtil.MAGENTA, ColorUtil.YELLOW, ColorUtil.CYAN]
        renderer = buildCategoryRenderer(colors)
        renderer.setZoomButtonsVisible(True)
        renderer.setZoomEnabled(True)
        renderer.setChartTitleTextSize(20)
        renderer.setDisplayValues(True)
        renderer.setShowLabels(True)
        r = renderer.getSeriesRendererAt(0)
        r.setGradientEnabled(True)
        r.setGradientStart(0, ColorUtil.BLUE)
        r.setGradientStop(0, ColorUtil.GREEN)
        r.setHighlighted(True)

        # Create the chart ... pass the values and renderer to the chart object.
        chart = PieChart(buildCategoryDataset("Project budget", values), renderer)

        # Wrap the chart in a Component so we can add it to a form
        c = ChartComponent(chart)

        # Create a form and show it.
        f = Form("Budget")
        f.setLayout(BorderLayout())
        f.addComponent(BorderLayout.CENTER, c)
        return f
    # end::the-components-of-codename-one-java-213[]
