# Python twin of graph-arrangements (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import DefaultGraphModel, GraphNode
from java.com.codename1.graph.arrange import ForceArrangement, LayeredArrangement, RadialArrangement, TreeArrangement
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-arrangements[]
    model = DefaultGraphModel()
    model.addNode(GraphNode("ceo", "CEO"))
    model.addNode(GraphNode("cto", "CTO"))
    model.addNode(GraphNode("cfo", "CFO"))
    model.addEdge("ceo", "cto")
    model.addEdge("ceo", "cfo")
    graph = NodeGraph(model)

    layered = LayeredArrangement()
    layered.setDirection(LayeredArrangement.LEFT_TO_RIGHT)
    graph.arrange(layered, True)

    tree = TreeArrangement()
    tree.setRootId("ceo")
    graph.arrange(tree, True)

    graph.arrange(RadialArrangement(), True)

    force = ForceArrangement()
    force.setIdealLength(140)
    graph.arrange(force, True)
    # end::graph-arrangements[]
