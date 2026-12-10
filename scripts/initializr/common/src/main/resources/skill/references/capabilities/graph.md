# com.codename1.graph

Public API in `com.codename1.graph` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractGraphModel |  | com.codename1.graph.AbstractGraphModel | The listener list, the lookups and the refusals every read-only model shares. | 
ArrangementResult |  | com.codename1.graph.arrange.ArrangementResult | Where an arrangement wants every node, and the bends it wants in the edges. | 
com.codename1.graph |  | com.codename1.graph | Graphs as data: nodes, the edges between them, the groups they belong to, and the arrangements that place them. | 
com.codename1.graph.arrange |  | com.codename1.graph.arrange | Automatic placement of the nodes of a com.codename1.graph.GraphModel. | 
ConnectionValidator |  | com.codename1.graph.ConnectionValidator | Decides whether an edge may be made. | 
DefaultGraphModel |  | com.codename1.graph.DefaultGraphModel | An editable graph kept in memory. | 
ForceArrangement |  | com.codename1.graph.arrange.ForceArrangement | An organic arrangement for networks: edges pull like springs and every node pushes every other away, until the graph settles. | 
GraphArrangement |  | com.codename1.graph.arrange.GraphArrangement | Places the nodes of a graph. | 
GraphChangeListener |  | com.codename1.graph.GraphChangeListener | Told when the nodes, edges or groups of a GraphModel change. | 
GraphEdge |  | com.codename1.graph.GraphEdge | A connection from one node to another, optionally from a port to a port. | 
GraphGroup |  | com.codename1.graph.GraphGroup | A labeled box drawn around the nodes whose group id names it, such as the services of one subsystem. | 
GraphJson |  | com.codename1.graph.GraphJson | Writes a graph as JSON and reads it back, to save a diagram or send it. | 
GraphModel |  | com.codename1.graph.GraphModel | The nodes, edges and groups a com.codename1.ui.graph.NodeGraph shows. | 
GraphNode |  | com.codename1.graph.GraphNode | A box in a graph: a position and a size in world units, a label, and optionally ports and a group. | 
GraphNodeTemplate |  | com.codename1.graph.GraphNodeTemplate | A kind of node a user can add: what a com.codename1.ui.graph.GraphPalette lists, and what a node editor calls a node type. | 
GraphPort |  | com.codename1.graph.GraphPort | A place on a GraphNode where edges attach, as in a node editor. | 
GraphShapes |  | com.codename1.graph.GraphShapes | The names of the outlines a view knows how to draw, for GraphNode.setShape. | 
LayeredArrangement |  | com.codename1.graph.arrange.LayeredArrangement | An arrangement for flows: every edge points the same way, from one layer to the next, with as few crossings as it can find. | 
RadialArrangement |  | com.codename1.graph.arrange.RadialArrangement | A tree on rings: the root at the centre and each level on a circle around it, every subtree in a wedge as wide as its share of the leaves. | 
TreeArrangement |  | com.codename1.graph.arrange.TreeArrangement | An arrangement for hierarchies, such as an org chart or a file tree: every node below its parent, parents centred over their children, and no subtree overlapping another. | 
