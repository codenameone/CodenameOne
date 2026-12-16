# com.codename1.charts

Public API in `com.codename1.charts` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractChart |  | com.codename1.charts.views.AbstractChart | (deprecated) An abstract class to be implemented by the chart rendering classes. | 
AreaSeries |  | com.codename1.charts.models.AreaSeries | (deprecated) A series for the category charts like the radar ones. | 
BarChart |  | com.codename1.charts.views.BarChart | (deprecated) Renders a bar chart based on an XYMultipleSeriesDataset. | 
BasicStroke |  | com.codename1.charts.renderers.BasicStroke | (deprecated) A descriptor for the stroke style. | 
BubbleChart |  | com.codename1.charts.views.BubbleChart | (deprecated) Displays series of XYValueSeries entries as proportional bubbles on top of an XYChart plot. | 
Canvas |  | com.codename1.charts.compat.Canvas | (deprecated) An internal compatibility class for use by the Charts library. | 
CategorySeries |  | com.codename1.charts.models.CategorySeries | (deprecated) A series for the category charts like the pie ones. | 
ChartComponent | legacy charts (use com.codename1.ui.chart.Chart) | com.codename1.charts.ChartComponent | (deprecated) The top level component for displaying charts | 
ChartUtil |  | com.codename1.charts.ChartUtil | (deprecated) A utility class for painting a chart onto a Graphics context. | 
ClickableArea |  | com.codename1.charts.views.ClickableArea | (deprecated)  | 
ColorUtil |  | com.codename1.charts.util.ColorUtil | (class) | 
com.codename1.charts |  | com.codename1.charts | The main ChartComponent Package | 
com.codename1.charts.compat |  | com.codename1.charts.compat | This package contains compatibility classes for internal use | 
com.codename1.charts.models |  | com.codename1.charts.models | Provides the classes that handle the data values (data model) to be used by displaying the charts. | 
com.codename1.charts.renderers |  | com.codename1.charts.renderers | Provides renderer classes that keep the chart rendering / drawing styles. | 
com.codename1.charts.transitions |  | com.codename1.charts.transitions | Animated transitions between chart series states. | 
com.codename1.charts.util |  | com.codename1.charts.util | Utility classes that provide helper methods used by most of the other packages. | 
com.codename1.charts.views |  | com.codename1.charts.views | Provides the classes that handle the actual rendering / drawing of the charts, based on the provided model and renderer. | 
CombinedXYChart |  | com.codename1.charts.views.CombinedXYChart | (deprecated) Aggregates multiple XYChart implementations into a single plot so different series can be visualised using different renderers (for example a line overlaid on top of a bar chart). | 
CubicLineChart |  | com.codename1.charts.views.CubicLineChart | (deprecated) Draws smooth curves through XY series values using cubic interpolation. | 
DefaultRenderer |  | com.codename1.charts.renderers.DefaultRenderer | (deprecated) An abstract renderer to be extended by the multiple series classes. | 
DialChart |  | com.codename1.charts.views.DialChart | (deprecated) Presents values from a CategorySeries as gauges on a dial. | 
DialRenderer |  | com.codename1.charts.renderers.DialRenderer | (deprecated) Dial chart renderer. | 
DoughnutChart |  | com.codename1.charts.views.DoughnutChart | (deprecated) Visualises a MultipleCategorySeries as concentric rings that share a common centre (also known as a doughnut chart). | 
GradientDrawable |  | com.codename1.charts.compat.GradientDrawable | (deprecated)  | 
LineChart |  | com.codename1.charts.views.LineChart | (deprecated) Plots series of X/Y points using straight line segments. | 
MathHelper |  | com.codename1.charts.util.MathHelper | (deprecated) Utility class for math operations. | 
MultipleCategorySeries |  | com.codename1.charts.models.MultipleCategorySeries | (deprecated) A series for the multiple category charts like the doughnut. | 
NumberFormat |  | com.codename1.charts.util.NumberFormat | (deprecated) this is an internal implementation class | 
Paint |  | com.codename1.charts.compat.Paint | (deprecated) DO NOT USE. | 
PathMeasure |  | com.codename1.charts.compat.PathMeasure | (deprecated)  | 
PieChart |  | com.codename1.charts.views.PieChart | (deprecated) Shows each value from a CategorySeries as a slice of a circle. | 
PieMapper |  | com.codename1.charts.views.PieMapper | (deprecated) PieChart Segment Selection Management. | 
PieSegment |  | com.codename1.charts.views.PieSegment | (deprecated) Holds A PieChart Segment | 
Point |  | com.codename1.charts.models.Point | (deprecated) A class to encapsulate the definition of a point. | 
PointStyle |  | com.codename1.charts.views.PointStyle | (deprecated) The chart point style enumerator. | 
RadarChart |  | com.codename1.charts.views.RadarChart | (deprecated) Draws multi-dimensional data as a web chart (also known as a radar or spider chart). | 
RangeBarChart |  | com.codename1.charts.views.RangeBarChart | (deprecated) Extends BarChart to support values that represent ranges rather than single points. | 
RangeCategorySeries |  | com.codename1.charts.models.RangeCategorySeries | (deprecated) A series for the range category charts like the range bar. | 
RangeStackedBarChart |  | com.codename1.charts.views.RangeStackedBarChart | (deprecated)  | 
RoundChart |  | com.codename1.charts.views.RoundChart | (deprecated) Base class for charts that render circular data representations such as pie charts, doughnut charts or gauges. | 
ScatterChart |  | com.codename1.charts.views.ScatterChart | (deprecated) Renders discrete X/Y points without connecting lines. | 
SeriesSelection |  | com.codename1.charts.models.SeriesSelection | (deprecated)  | 
SeriesTransition |  | com.codename1.charts.transitions.SeriesTransition | (deprecated) A base class for series transitions of ChartComponent. | 
SimpleSeriesRenderer |  | com.codename1.charts.renderers.SimpleSeriesRenderer | (deprecated) A simple series renderer. | 
TimeChart |  | com.codename1.charts.views.TimeChart | (deprecated) Specialised LineChart that formats the X axis as dates or times. | 
TimeSeries |  | com.codename1.charts.models.TimeSeries | (deprecated) A series for the date / time charts. | 
XYChart |  | com.codename1.charts.views.XYChart | (deprecated) The XY chart rendering class. | 
XYMultipleSeriesDataset |  | com.codename1.charts.models.XYMultipleSeriesDataset | (deprecated) A series that includes 0 to many XYSeries. | 
XYMultipleSeriesRenderer |  | com.codename1.charts.renderers.XYMultipleSeriesRenderer | (deprecated) Multiple XY series renderer. | 
XYMultiSeriesTransition |  | com.codename1.charts.transitions.XYMultiSeriesTransition | (deprecated) A transition to animate the values of a MultipleSeriesDataset (used by BarChart). | 
XYSeries |  | com.codename1.charts.models.XYSeries | (deprecated) An XY series encapsulates values for XY charts like line, time, area, scatter... | 
XYSeriesRenderer |  | com.codename1.charts.renderers.XYSeriesRenderer | (deprecated) A renderer for the XY type series. | 
XYSeriesTransition |  | com.codename1.charts.transitions.XYSeriesTransition | (deprecated) A transition for enabling animations between different values in an XYSeries. | 
XYValueSeries |  | com.codename1.charts.models.XYValueSeries | (deprecated) An extension of the XY series which adds a third dimension. | 
XYValueSeriesTransition |  | com.codename1.charts.transitions.XYValueSeriesTransition | (deprecated) A transition for enabling animations between different values in an XYSeries. | 
