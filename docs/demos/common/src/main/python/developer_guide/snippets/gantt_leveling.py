# Python twin of gantt-leveling (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.scheduling import GanttTask, ProjectModel, ResourceLeveler, ScheduleResource, TimeMath, WorkCalendar
from java.com.codename1.ui import Dialog
from java.java.lang import System


def snippet():
    # tag::gantt-leveling[]
    calendar = WorkCalendar()
    project = ProjectModel(calendar, System.currentTimeMillis())
    project.addResource(ScheduleResource("dev", "Developer"))
    # Two tasks at once for somebody there is one of.
    project.addTask(GanttTask("api", "API", 3 * calendar.getMillisPerDay()).assign("dev"))
    project.addTask(GanttTask("screens", "Screens", 2 * calendar.getMillisPerDay()).assign("dev"))
    project.update()

    if not ResourceLeveler.findOverallocations(project).isEmpty():
        proposal = ResourceLeveler.level(project)
        slip = proposal.getFinishAfter() - proposal.getFinishBefore()
        if proposal.isChanged() and Dialog.show("Level resources",
                str(proposal.getChangedTasks().size()) + " tasks move; the project ends "
                + str(slip // TimeMath.DAY) + " days later.", "Apply", "Cancel"):
            proposal.apply()
    # end::gantt-leveling[]
