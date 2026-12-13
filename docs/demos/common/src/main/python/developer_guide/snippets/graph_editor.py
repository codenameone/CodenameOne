# Python twin of graph-editor (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import DefaultGraphModel, GraphNode
from java.com.codename1.ui.graph import NodeGraph


def snippet():
    # tag::graph-editor[]
    model = DefaultGraphModel()
    model.addNode(GraphNode("noise", "Noise", 0, 0, 160, 90)
            .addOutput("out", "Value", "float"))
    model.addNode(GraphNode("color", "Color ramp", 240, 0, 160, 90)
            .addInput("in", "Factor", "float")
            .addOutput("out", "Color", "color"))
    model.addNode(GraphNode("material", "Material", 480, 0, 160, 110)
            .addInput("base", "Base color", "color")
            .addInput("rough", "Roughness", "float"))

    graph = NodeGraph(model)
    graph.setEditingEnabled(True)
    graph.setGridVisible(True)
    graph.setSnap(20)
    graph.setEdgeStyle(NodeGraph.EDGE_CURVED)
    # end::graph-editor[]
