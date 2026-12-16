# com.codename1.ui.graph

Public API in `com.codename1.ui.graph` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.ui.graph |  | com.codename1.ui.graph | NodeGraph: a pannable, zoomable view of a com.codename1.graph.GraphModel where nodes are dragged, connected and grouped. | 
DefaultGraphEdgeRenderer |  | com.codename1.ui.graph.DefaultGraphEdgeRenderer | Paints an edge as a line with an arrowhead on a directed edge and its label in a pill at the middle. | 
DefaultGraphNodeRenderer |  | com.codename1.ui.graph.DefaultGraphNodeRenderer | Paints a node as a rounded card: a coloured strip on the leading edge, the label, the description under it, and the ports on the sides with their labels inside the card. | 
GraphAdapter |  | com.codename1.ui.graph.GraphAdapter | A GraphListener that refuses nothing and ignores everything; override what you need. | 
GraphEdgeRenderer |  | com.codename1.ui.graph.GraphEdgeRenderer | Paints an edge along the path the graph computed for it. | 
GraphListener |  | com.codename1.ui.graph.GraphListener | What a NodeGraph tells an application about. | 
GraphNodeRenderer |  | com.codename1.ui.graph.GraphNodeRenderer | Paints a node. | 
GraphPalette |  | com.codename1.ui.graph.GraphPalette | The kinds of node a NodeGraph can be given, as a strip of items to drag onto it: the shapes of a flow chart, or the node types of a node editor. | 
GraphShape |  | com.codename1.ui.graph.GraphShape | The outline of a node: what GraphNode.setShape names. | 
GraphShapeRegistry |  | com.codename1.ui.graph.GraphShapeRegistry | The outlines behind the names of GraphShapes, and the place to add outlines of your own. | 
NodeComponentFactory |  | com.codename1.ui.graph.NodeComponentFactory | Makes a real component for a node's body, such as a slider in a node editor. | 
NodeGraph | node editor, flow diagram, node graph, diagram editor, react-flow | com.codename1.ui.graph.NodeGraph | A pannable, zoomable view of a GraphModel where nodes are dragged, connected and grouped: a system diagram, a mind map, or a node editor. | 
PortEditorFactory |  | com.codename1.ui.graph.PortEditorFactory | Makes the small component beside an input port in which its value is typed while nothing is connected to it, as node editors do. | 
