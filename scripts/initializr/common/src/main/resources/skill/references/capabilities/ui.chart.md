# com.codename1.ui.chart

Public API in `com.codename1.ui.chart` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Annotation |  | com.codename1.ui.chart.Annotation | A reference line, shaded band or label laid over a cartesian chart: a target, a threshold, a weekend, a release date. | 
Axis |  | com.codename1.ui.chart.axis.Axis | Base of every chart axis. | 
BarSeries |  | com.codename1.ui.chart.series.BarSeries | Vertical columns, or horizontal bars when the chart is rotated. | 
BoxPlotSeries |  | com.codename1.ui.chart.series.BoxPlotSeries | Box and whisker plots: the median, the interquartile box and the whiskers of each group. | 
CandlestickSeries |  | com.codename1.ui.chart.series.CandlestickSeries | Open/high/low/close prices drawn as candlesticks, OHLC bars or Heikin-Ashi candles. | 
CategoricalSeries |  | com.codename1.ui.chart.series.CategoricalSeries | Base of series made of named parts that fill the plot: pie slices, funnel stages. | 
CategoryAxis |  | com.codename1.ui.chart.axis.CategoryAxis | An axis of named, evenly spaced categories. | 
Chart | chart, graph, plot, MPAndroidChart, Charts (iOS), recharts, chart.js, fl_chart, line chart, bar chart, pie chart, candlestick, heatmap, sankey, treemap | com.codename1.ui.chart.Chart | An interactive, animated chart. | 
Chart3DPainter |  | com.codename1.ui.chart.Chart3DPainter | Paints the three dimensional charts office documents carry -- columns, bars, lines, areas and pies -- from their data and a View3D. | 
ChartContext |  | com.codename1.ui.chart.ChartContext | Everything a series needs to paint one frame: graphics, the plot rectangle, the axes and how far the current animation has progressed. | 
ChartPoint |  | com.codename1.ui.chart.ChartPoint | A data point the user tapped, hovered or selected. | 
ChartTheme |  | com.codename1.ui.chart.ChartTheme | Colours a chart is painted with. | 
ColorScale |  | com.codename1.ui.chart.ColorScale | Maps numbers to colours for heatmaps: a sequence of colour stops interpolated linearly. | 
com.codename1.ui.chart |  | com.codename1.ui.chart | Modern, interactive and animated charts. | 
com.codename1.ui.chart.axis |  | com.codename1.ui.chart.axis | Chart axes: numeric, logarithmic, category and time scales, and the nice-number tick generator they share. | 
com.codename1.ui.chart.indicator |  | com.codename1.ui.chart.indicator | Technical indicators for financial charts: moving averages, Bollinger bands, RSI and MACD. | 
com.codename1.ui.chart.layout |  | com.codename1.ui.chart.layout | Label collision layout and the geometric solvers behind treemaps and flow diagrams. | 
com.codename1.ui.chart.series |  | com.codename1.ui.chart.series | The chart series. | 
Downsample |  | com.codename1.ui.chart.series.Downsample | Largest-Triangle-Three-Buckets downsampling (Steinarsson, 2013): picks the points of a long series that keep its visual shape, so a million samples can be handed to a chart as a few thousand. | 
ErrorBarSeries |  | com.codename1.ui.chart.series.ErrorBarSeries | Values with an uncertainty interval, drawn as a marker with whiskers. | 
FlameGraphSeries |  | com.codename1.ui.chart.series.FlameGraphSeries | A flame graph: each node is a bar as wide as its share of its parent, and its children sit on top of it, so the widest stacks are where the time (or memory, or any other total) goes. | 
FunnelSeries |  | com.codename1.ui.chart.series.FunnelSeries | A funnel: stages of a process as centred bands whose widths are proportional to their values, each labelled with its value and the share of the first stage that reached it. | 
GaugeSeries |  | com.codename1.ui.chart.series.GaugeSeries | A gauge: one value on a curved scale, with optional coloured bands such as green / amber / red zones. | 
HeatmapSeries |  | com.codename1.ui.chart.series.HeatmapSeries | A heatmap: a grid of cells coloured by value. | 
HierarchySeries |  | com.codename1.ui.chart.series.HierarchySeries | Base of the hierarchical series. | 
HistogramSeries |  | com.codename1.ui.chart.series.HistogramSeries | A histogram: samples counted into equal width bins and drawn as touching bars. | 
Indicators |  | com.codename1.ui.chart.indicator.Indicators | Technical indicators computed from price arrays. | 
LabelLayout |  | com.codename1.ui.chart.layout.LabelLayout | Places text so no two labels overlap. | 
LegendListener |  | com.codename1.ui.chart.LegendListener | Notified when the user taps a legend entry, whether or not the tap toggled the series (see Chart#setLegendToggles(boolean)). | 
LineSeries |  | com.codename1.ui.chart.series.LineSeries | A line, spline, step or area series. | 
LogAxis |  | com.codename1.ui.chart.axis.LogAxis | A base 10 logarithmic axis for data spanning orders of magnitude. | 
NumberAxis |  | com.codename1.ui.chart.axis.NumberAxis | A linear numeric axis, the default for both directions of a cartesian chart. | 
PieSeries |  | com.codename1.ui.chart.series.PieSeries | A pie or doughnut chart. | 
RadarSeries |  | com.codename1.ui.chart.series.RadarSeries | A radar (spider) chart: one polygon per series over a shared set of spokes. | 
RangeBarSeries |  | com.codename1.ui.chart.series.RangeBarSeries | Floating bars that span from a start value to an end value: schedules, temperature ranges, price ranges. | 
RangeListener |  | com.codename1.ui.chart.RangeListener | Receives the range the user selects by dragging across a chart with brushing on. | 
SankeyLayout |  | com.codename1.ui.chart.layout.SankeyLayout | Positions the nodes and links of a sankey diagram. | 
SankeySeries |  | com.codename1.ui.chart.series.SankeySeries | A sankey diagram: flows between stages drawn as bands whose thickness is the flow's value. | 
ScatterSeries |  | com.codename1.ui.chart.series.ScatterSeries | Unconnected points. | 
SelectionListener |  | com.codename1.ui.chart.SelectionListener | Notified when the user selects a data point by tapping or clicking it. | 
Series |  | com.codename1.ui.chart.Series | One data series. | 
SessionTimeAxis |  | com.codename1.ui.chart.axis.SessionTimeAxis | A time axis that skips the gaps between sessions: weekends, holidays, overnight hours. | 
Shapes |  | com.codename1.ui.chart.layout.Shapes | Path builders shared by the radial and flow charts. | 
Sparkline | sparkline, mini chart, inline trend | com.codename1.ui.chart.Sparkline | A word sized chart for list rows, table cells and dashboards: a line, area or bar trend with no axes, legend or interaction, cheap enough to have hundreds on screen. | 
Squarify |  | com.codename1.ui.chart.layout.Squarify | The squarified treemap layout of Bruls, Huizing and van Wijk: rectangles with areas proportional to values and aspect ratios as close to square as the greedy row filling allows, which keeps small cells readable. | 
SunburstSeries |  | com.codename1.ui.chart.series.SunburstSeries | A sunburst: the hierarchy as concentric rings, the root in the centre and each level one ring further out, every node's angle proportional to its value. | 
Ticks |  | com.codename1.ui.chart.axis.Ticks | "Nice number" tick generation: steps of 1, 2, 2.5 or 5 times a power of ten, so axis labels read as round values instead of whatever the data range happened to divide into. | 
TimeAxis |  | com.codename1.ui.chart.axis.TimeAxis | A time axis whose values are milliseconds since the epoch. | 
TooltipRenderer |  | com.codename1.ui.chart.TooltipRenderer | Customizes the text of the tooltip. | 
TreemapSeries |  | com.codename1.ui.chart.series.TreemapSeries | A squarified treemap: every node is a rectangle whose area is proportional to its value, nested inside its parent. | 
TreeNode |  | com.codename1.ui.chart.TreeNode | A node of hierarchical data for treemaps and sunbursts. | 
ValueFormatter |  | com.codename1.ui.chart.ValueFormatter | Turns a data value into the text an axis, tooltip or data label shows. | 
View3D |  | com.codename1.ui.chart.View3D | How a three dimensional chart is viewed: the rotation, depth and perspective an Office chart records in c:view3D, plus the gap between rows of depth and the shape of a bar. | 
VolumeSeries |  | com.codename1.ui.chart.series.VolumeSeries | Traded volume per period, each bar coloured by whether its period closed up or down. | 
WaterfallSeries |  | com.codename1.ui.chart.series.WaterfallSeries | A waterfall (bridge) chart: each bar starts where the previous one ended, so a sequence of gains and losses reads as a running total. | 
XYSeries |  | com.codename1.ui.chart.series.XYSeries | A series of (x, y) points in primitive arrays. | 
