# com.codename1.kanban

Public API in `com.codename1.kanban` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractKanbanModel |  | com.codename1.kanban.AbstractKanbanModel | A model that looks things up by walking its lists and refuses every edit: what a board that is only shown needs. | 
com.codename1.kanban |  | com.codename1.kanban | Boards as data: columns, the cards in them, and the swimlanes across them. | 
DefaultKanbanModel |  | com.codename1.kanban.DefaultKanbanModel | A board kept in memory that accepts every edit. | 
KanbanCard |  | com.codename1.kanban.KanbanCard | A card of a board: a task, a ticket, a lead. | 
KanbanChangeListener |  | com.codename1.kanban.KanbanChangeListener | Told when a board's model changed. | 
KanbanColumn |  | com.codename1.kanban.KanbanColumn | A column of a board: a stage the cards pass through. | 
KanbanJson |  | com.codename1.kanban.KanbanJson | Saves a board as JSON and reads it back. | 
KanbanLane |  | com.codename1.kanban.KanbanLane | A swimlane: a row across every column of a board, such as a team, an epic or a priority. | 
KanbanModel |  | com.codename1.kanban.KanbanModel | The columns, lanes and cards of a board, and the edits a user may make. | 
