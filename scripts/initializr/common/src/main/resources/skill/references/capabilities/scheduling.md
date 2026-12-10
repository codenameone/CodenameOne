# com.codename1.scheduling

Public API in `com.codename1.scheduling` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractScheduleModel |  | com.codename1.scheduling.AbstractScheduleModel | The listener list and the refusals every read-only model shares. | 
CalendarScheduleModel |  | com.codename1.scheduling.CalendarScheduleModel | A schedule read from a CalendarSource: the device's calendars, CalDAV, Google or Microsoft. | 
com.codename1.scheduling |  | com.codename1.scheduling | Schedules and projects as data: what a Scheduler or a Gantt shows, and the engine that works out a project's dates. | 
DefaultScheduleModel |  | com.codename1.scheduling.DefaultScheduleModel | A schedule held in memory, which accepts every edit. | 
GanttTask |  | com.codename1.scheduling.GanttTask | A task in a project: a piece of work, a milestone, or a summary of the tasks under it. | 
LevelingResult |  | com.codename1.scheduling.LevelingResult | What ResourceLeveler.level proposes: a delay for some tasks, and what the project would look like with them. | 
ProjectChangeListener |  | com.codename1.scheduling.ProjectChangeListener | Told when a ProjectModel changes: a task, a link, or the dates a scheduling pass produced. | 
ProjectModel |  | com.codename1.scheduling.ProjectModel | A project: a tree of tasks, the links between them, the resources they use and the calendar their durations are measured in. | 
ProjectScheduler |  | com.codename1.scheduling.ProjectScheduler | Works out when every task of a project happens. | 
ResourceAssignment |  | com.codename1.scheduling.ResourceAssignment | How much of a resource a task uses while it runs. | 
ResourceLeveler |  | com.codename1.scheduling.ResourceLeveler | Finds where a project asks more of a resource than there is, and proposes delays that take the excess away. | 
ResourceOverallocation |  | com.codename1.scheduling.ResourceOverallocation | A stretch of time in which the tasks assigned to a resource need more of it than there is. | 
ScheduleChangeListener |  | com.codename1.scheduling.ScheduleChangeListener | Told when the items or resources of a ScheduleModel change. | 
ScheduleItem |  | com.codename1.scheduling.ScheduleItem | One thing on a schedule: an appointment, a shift, a block of busy time. | 
ScheduleModel |  | com.codename1.scheduling.ScheduleModel | What a Scheduler shows and edits. | 
ScheduleResource |  | com.codename1.scheduling.ScheduleResource | Something work is booked against: a person, a room, a machine, a calendar. | 
TaskDependency |  | com.codename1.scheduling.TaskDependency | A link between two tasks: the successor waits for the predecessor. | 
TimeMath |  | com.codename1.scheduling.TimeMath | Calendar arithmetic on epoch milliseconds in a time zone. | 
WorkCalendar |  | com.codename1.scheduling.WorkCalendar | The hours work happens in: a weekly pattern, and the days that differ from it. | 
