# Python twin of graph-palette (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.graph import GraphNodeTemplate, GraphShapes
from java.com.codename1.ui import Container
from java.com.codename1.ui.graph import GraphPalette, NodeGraph
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::graph-palette[]
    graph = NodeGraph()
    palette = GraphPalette(graph)
    palette.add(GraphNodeTemplate("Step").setShape(GraphShapes.RECT))
    palette.add(GraphNodeTemplate("Decision")
            .setShape(GraphShapes.DECISION).setSize(110, 70))
    palette.add(GraphNodeTemplate("Stored data").setShape(GraphShapes.DATABASE))
    palette.add(GraphNodeTemplate("Multiply")
            .addInput("a", "A", "number")
            .addInput("b", "B", "number")
            .addOutput("out", "Result", "number"))

    editor = Container(BorderLayout())
    editor.add(BorderLayout.WEST, palette)
    editor.add(BorderLayout.CENTER, graph)
    # end::graph-palette[]
