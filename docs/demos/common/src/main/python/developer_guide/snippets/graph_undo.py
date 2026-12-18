# Python twin of graph-undo (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Button
from java.com.codename1.ui.graph import NodeGraph
from java.com.codename1.util import UndoHistory


def snippet():
    # tag::graph-undo[]
    graph = NodeGraph()
    # every edit goes into the application's history; one button serves
    # the graph and any other component that records into it
    history = UndoHistory.getGlobal()
    undo = Button("Undo")
    undo.addActionListener(lambda e: graph.undo())
    history.addListener(lambda h: undo.setEnabled(h.canUndo()))
    redo = Button("Redo")
    redo.addActionListener(lambda e: graph.redo())
    copy = Button("Copy")
    copy.addActionListener(lambda e: graph.copySelection())
    paste = Button("Paste")
    paste.addActionListener(lambda e: graph.paste())
    duplicate = Button("Duplicate")
    duplicate.addActionListener(lambda e: graph.duplicateSelection())
    # end::graph-undo[]
