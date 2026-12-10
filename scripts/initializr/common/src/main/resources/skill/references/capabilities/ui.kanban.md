# com.codename1.ui.kanban

Public API in `com.codename1.ui.kanban` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.ui.kanban |  | com.codename1.ui.kanban | A Kanban board: columns of cards that are dragged from one stage to the next. | 
DefaultKanbanCardRenderer |  | com.codename1.ui.kanban.DefaultKanbanCardRenderer | The renderer a board starts with: a card with its title, up to two lines of description, its tags as small labels and its badge, and a strip of colour down its leading edge when its style key has one. | 
KanbanAdapter |  | com.codename1.ui.kanban.KanbanAdapter | A KanbanListener that does nothing and allows every edit. | 
KanbanBoard | kanban board, trello board, task board | com.codename1.ui.kanban.KanbanBoard | A Kanban board: columns of cards, dragged from one stage to the next. | 
KanbanCardFactory |  | com.codename1.ui.kanban.KanbanCardFactory | Makes a real component for the inside of a card: a progress bar, a row of avatars, a button. | 
KanbanCardRenderer |  | com.codename1.ui.kanban.KanbanCardRenderer | Paints the cards of a KanbanBoard, and says how tall each is. | 
KanbanListener |  | com.codename1.ui.kanban.KanbanListener | What a KanbanBoard tells an application about. | 
