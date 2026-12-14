"""The circle: the people a person follows, and the people they follow, drawn
as a graph with the person in the middle. Tapping a face opens its profile."""
from java.com.codename1.appkit import Net
from java.com.codename1.components import Avatar
from java.com.codename1.graph import DefaultGraphModel, GraphEdge, GraphNode
from java.com.codename1.graph.arrange import RadialArrangement
from java.com.codename1.ui import Font, Label
from java.com.codename1.ui.graph import GraphAdapter, NodeGraph
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.util import UITimer

from plaza.net import api
from plaza.ui import ui

_FIRST = 12
_SECOND = 4
_SIDE = 84.0
_BOLD = Font.createTrueTypeFont("native:MainBold", "native:MainBold")
_REGULAR = Font.createTrueTypeFont("native:MainRegular", "native:MainRegular")


class _Taps(GraphAdapter):
    def __init__(self, owner):
        super().__init__()
        self._owner = owner

    def selectionChanged(self, g):
        picked = g.getSelectedNodes()
        if picked.size() == 1 and self._owner._root != picked.get(0).getId():
            who = picked.get(0).getId()
            g.select(None)
            from plaza.feed import personform
            personform.show(self._owner._form, who)


class CircleForm:
    def __init__(self, previous, username, displayName):
        self._root = username
        self._model = DefaultGraphModel()
        self._graph = NodeGraph(self._model)
        self._known = set()
        self._pending = 0
        self._form = ui.form("Circle", "Circle")
        ui.back(self._form, previous)
        g = self._graph
        g.setName("circle")
        g.setEditingEnabled(False)
        g.setGridVisible(False)
        g.setEdgeStyle(NodeGraph.EDGE_CURVED)
        g.setNodeRenderer(_paintPerson)
        g.addGraphListener(_Taps(self))
        hint = Label("Tap a face to open the profile", "PzMuted")
        hint.setName("circleHint")
        self._form.add(BorderLayout.NORTH, hint)
        self._form.add(BorderLayout.CENTER, g)
        self._person(username, displayName, None)
        self._model.getNode(username).setDescription("root")

    def expand(self, username, limit, first):
        self._pending += 1

        def found(people):
            added = 0
            for card in people:
                if added >= limit:
                    break
                fresh = self._person(card.username(), card.displayName(), username)
                if not fresh:
                    self._edge(username, card.username())
                if fresh and first:
                    self.expand(card.username(), _SECOND, False)
                added += 1
            self._done()

        api.social().following(username, Net.to(found, lambda status, message: self._done()))

    def _done(self):
        self._pending -= 1
        rings = RadialArrangement()
        rings.setRootId(self._root)
        rings.setRingGap(_SIDE * 2.2)
        self._graph.arrange(rings, True)
        if self._pending == 0:
            UITimer.timer(520, False, self._form, lambda: self._graph.fitToView())

    def _person(self, username, displayName, origin):
        """Adds a face; answers whether it was new."""
        if username in self._known:
            return False
        self._known.add(username)
        node = GraphNode(username, username if displayName is None else displayName, 0, 0, _SIDE, _SIDE * 1.3)
        self._model.addNode(node)
        if origin is not None:
            self._edge(origin, username)
        return True

    def _edge(self, origin, to):
        id = origin + ">" + to
        if self._model.getEdge(id) is None and origin != to:
            self._model.addEdge(GraphEdge(id, origin, to))


def _paintPerson(g, graph, node, x, y, w, h, selected):
    aa = g.isAntiAliased()
    g.setAntiAliased(True)
    name = node.getLabel()
    d = min(w, h * 10 // 13)
    cx = x + (w - d) // 2
    if node.getDescription() is not None or selected:
        g.setColor(0xf6c453)
        ring = max(2, d // 14)
        g.fillArc(cx - ring, y - ring, d + ring * 2, d + ring * 2, 0, 360)
    g.setColor(Avatar.colorFor(name))
    g.fillArc(cx, y, d, d, 0, 360)
    big = _BOLD.derive(max(6.0, d / 2.6), Font.STYLE_BOLD)
    initials = ui.initials(name)
    g.setFont(big)
    g.setColor(0xffffff)
    g.drawString(initials, cx + (d - big.stringWidth(initials)) // 2, y + (d - big.getHeight()) // 2)
    small = _REGULAR.derive(max(5.0, d / 5.5), Font.STYLE_PLAIN)
    if name is None:
        first = ""
    elif name.find(" ") > 0:
        first = name[:name.find(" ")]
    else:
        first = name
    g.setFont(small)
    g.setColor(0x334155)
    g.drawString(first, x + (w - small.stringWidth(first)) // 2, y + d + max(1, d // 16))
    g.setAntiAliased(aa)


def show(previous, username, displayName):
    screen = CircleForm(previous, username, displayName)
    screen._form.show()
    screen.expand(username, _FIRST, True)
