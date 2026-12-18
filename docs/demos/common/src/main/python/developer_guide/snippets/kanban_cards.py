# Python twin of kanban-cards (Kanban-Board.asciidoc).
from java.com.codename1.kanban import DefaultKanbanModel, KanbanCard, KanbanColumn
from java.com.codename1.ui import Component, Slider
from java.com.codename1.ui.kanban import DefaultKanbanCardRenderer, KanbanBoard
from java.java.lang import Integer


def snippet():
    # tag::kanban-cards[]
    model = DefaultKanbanModel()
    model.addColumn(KanbanColumn("todo", "To do"))
    model.addCard("todo", KanbanCard("c2", "Crash on start"))
    board = KanbanBoard(model)
    renderer = DefaultKanbanCardRenderer()
    renderer.setAccent("bug", 0xd93025)
    renderer.setTagColor("ui", 0x34a853)
    board.setCardRenderer(renderer)
    board.getModel().getCard("c2").setStyleKey("bug")

    def createComponent(b, card):
        if not isinstance(card.getUserData(), Integer):
            return None
        progress = Slider()
        progress.setProgress(card.getUserData().intValue())
        return progress

    board.setCardFactory(createComponent)
    # end::kanban-cards[]
