# Python twin of graph-flowchart (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import DefaultGraphModel, GraphEdge, GraphGroup, GraphNode, GraphShapes
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-flowchart[]
    model = DefaultGraphModel()
    model.addGroup(GraphGroup.lane("shop", "Shop", True, 0, 0, 620, 150))
    model.addGroup(GraphGroup.lane("warehouse", "Warehouse", True, 0, 150, 620, 150))

    start = (GraphNode("start", "Order placed", 50, 48, 110, 54)
            .setShape(GraphShapes.TERMINATOR))
    start.setGroupId("shop")
    model.addNode(start)
    paid = (GraphNode("paid", "Paid?", 220, 40, 110, 70)
            .setShape(GraphShapes.DECISION))
    paid.setGroupId("shop")
    model.addNode(paid)
    cancel = (GraphNode("cancel", "Cancelled", 400, 48, 110, 54)
            .setShape(GraphShapes.TERMINATOR))
    cancel.setGroupId("shop")
    model.addNode(cancel)
    stock = (GraphNode("stock", "Stock", 50, 198, 110, 54)
            .setShape(GraphShapes.DATABASE))
    stock.setGroupId("warehouse")
    model.addNode(stock)
    pick = (GraphNode("pick", "Pick items", 220, 198, 110, 54)
            .setShape(GraphShapes.SUBPROCESS))
    pick.setGroupId("warehouse")
    model.addNode(pick)
    ship = (GraphNode("ship", "Ship", 400, 198, 110, 54)
            .setShape(GraphShapes.DATA))
    ship.setGroupId("warehouse")
    model.addNode(ship)

    model.addEdge("start", "paid")
    model.addEdge("paid", "cancel").setLabel("no")
    model.addEdge("paid", "pick").setLabel("yes")
    model.addEdge("pick", "ship")
    reads = model.addEdge("stock", "pick")
    reads.setLineStyle(GraphEdge.LINE_DASHED)
    reads.setTargetArrow(GraphEdge.ARROW_OPEN)

    graph = NodeGraph(model)
    graph.setEdgeStyle(NodeGraph.EDGE_ORTHOGONAL)
    graph.setEditingEnabled(True)
    graph.setResizable(True)
    # end::graph-flowchart[]
