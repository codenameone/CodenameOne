# com.codename1.ui.scheduler

Public API in `com.codename1.ui.scheduler` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.ui.scheduler |  | com.codename1.ui.scheduler | Components that show schedules and projects: Scheduler for the items of a com.codename1.scheduling.ScheduleModel by day, week, month, agenda or resource. | 
DefaultGanttBarRenderer |  | com.codename1.ui.scheduler.DefaultGanttBarRenderer | The renderer a Gantt starts with: a rounded bar with its progress filled in, a bracket for a summary and a diamond for a milestone. | 
DefaultScheduleItemRenderer |  | com.codename1.ui.scheduler.DefaultScheduleItemRenderer | The renderer a Scheduler starts with: a rounded block in the item's colour with its title, and its time and detail where they fit. | 
Gantt | gantt chart, project timeline | com.codename1.ui.scheduler.Gantt | A Gantt chart of a ProjectModel: the tree of tasks in a table on the left, a bar for each against a time axis on the right, the links between them, and under them how much of every resource the plan asks for. | 
GanttAdapter |  | com.codename1.ui.scheduler.GanttAdapter | A GanttListener that does nothing and refuses nothing. | 
GanttBarRenderer |  | com.codename1.ui.scheduler.GanttBarRenderer | Paints one task of a Gantt chart: a bar, a summary bracket or a milestone. | 
GanttListener |  | com.codename1.ui.scheduler.GanttListener | What a Gantt tells an application about. | 
ScheduleItemRenderer |  | com.codename1.ui.scheduler.ScheduleItemRenderer | Paints one item of a Scheduler. | 
SchedulePrinter |  | com.codename1.ui.scheduler.SchedulePrinter | Prints a Scheduler or a Gantt chart, or exports it as images or a PDF. | 
Scheduler | scheduler, calendar day view, week view, event calendar UI, agenda, fullcalendar | com.codename1.ui.scheduler.Scheduler | A schedule on screen: the items of a ScheduleModel by day, week, month, as an agenda, or by resource. | 
SchedulerAdapter |  | com.codename1.ui.scheduler.SchedulerAdapter | A SchedulerListener that does nothing and refuses nothing. | 
SchedulerListener |  | com.codename1.ui.scheduler.SchedulerListener | What a Scheduler tells an application about. | 
