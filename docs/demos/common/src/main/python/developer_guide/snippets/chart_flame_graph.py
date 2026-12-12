# Python twin of chart-flame-graph.
from java.com.codename1.ui.chart import Chart, TreeNode
from java.com.codename1.ui.chart.series import FlameGraphSeries


def snippet():
    # tag::chart-flame-graph[]
    main = TreeNode("main")
    request = main.add(TreeNode("handleRequest"))
    parse = request.add(TreeNode("parseJson"))
    parse.add(TreeNode("readToken", 14))
    parse.add(TreeNode("self", 6))
    render = request.add(TreeNode("render"))
    layout = render.add(TreeNode("layout"))
    layout.add(TreeNode("measureText", 18))
    layout.add(TreeNode("self", 7))
    paint = render.add(TreeNode("paint"))
    paint.add(TreeNode("fillRect", 12))
    paint.add(TreeNode("drawString", 16))
    request.add(TreeNode("log", 5))
    gc = main.add(TreeNode("gc"))
    gc.add(TreeNode("mark", 9))
    gc.add(TreeNode("sweep", 6))
    main.add(TreeNode("idle", 7))
    chart = Chart().setTitle("CPU time (ms)").setLegendPosition(Chart.LEGEND_NONE)
    chart.addSeries(FlameGraphSeries("CPU", main))
    # end::chart-flame-graph[]
