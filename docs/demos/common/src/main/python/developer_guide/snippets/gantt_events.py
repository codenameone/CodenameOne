# Python twin of gantt-events.
from java.com.codename1.scheduling import ProjectModel, WorkCalendar
from java.com.codename1.ui.scheduler import Gantt, GanttAdapter
from java.java.lang import System


# tag::gantt-events[]
class _PlanEvents(GanttAdapter):
    def taskChanging(self, g, task, start, end):
        # A task that is finished stays where it is.
        return task.getPercentComplete() < 100

    def linkCreating(self, g, predecessor, successor):
        return not successor.isSummary()


def show_plan():
    project = ProjectModel(WorkCalendar(), System.currentTimeMillis())
    gantt = Gantt(project)
    gantt.addGanttListener(_PlanEvents())

    # What the plan was, drawn as a ghost bar under what it becomes.
    project.captureBaseline()
    gantt.setShowBaseline(True)
    return gantt
# end::gantt-events[]
