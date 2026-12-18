# Python twin of graph-first (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import DefaultGraphModel, GraphNode
from java.com.codename1.graph.arrange import LayeredArrangement
from java.com.codename1.ui import Form
from java.com.codename1.ui.graph import NodeGraph
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::graph-first[]
    model = DefaultGraphModel()
    model.addNode(GraphNode("web", "Web app"))
    model.addNode(GraphNode("api", "API gateway"))
    model.addNode(GraphNode("orders", "Orders"))
    model.addNode(GraphNode("billing", "Billing"))
    model.addNode(GraphNode("db", "Database"))
    model.addEdge("web", "api")
    model.addEdge("api", "orders")
    model.addEdge("api", "billing")
    model.addEdge("orders", "db")
    model.addEdge("billing", "db")

    graph = NodeGraph(model)
    graph.arrange(LayeredArrangement(), False)

    form = Form("Services", BorderLayout())
    form.add(BorderLayout.CENTER, graph)
    form.show()
    graph.fitToView()
    # end::graph-first[]
