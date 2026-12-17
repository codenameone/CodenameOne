# Python twin of gantt-first (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.scheduling import GanttTask, ProjectModel, ScheduleResource, TaskDependency, TimeMath, WorkCalendar
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Gantt
from java.java.lang import System
from java.java.time import ZoneId


def snippet():
    # tag::gantt-first[]
    day = TimeMath.DAY
    calendar = WorkCalendar(ZoneId.systemDefault())
    project = ProjectModel(calendar,
                           TimeMath.startOfDay(System.currentTimeMillis(), calendar.getZone()))
    project.addResource(ScheduleResource("dev", "Developer"))
    project.addResource(ScheduleResource("qa", "Tester"))

    # A duration is working time: three days of the calendar's hours.
    workDay = calendar.getMillisPerDay()
    build = GanttTask("build", "Build")
    api = GanttTask("api", "API", 3 * workDay).assign("dev")
    screens = GanttTask("screens", "Screens", 5 * workDay).assign("dev")
    testing = GanttTask("test", "Testing", 2 * workDay).assign("qa")
    release = GanttTask("release", "Release", 0)

    project.addTask(build)
    project.addTask(build, api)
    project.addTask(build, screens)
    project.addTask(testing)
    project.addTask(release)

    project.link(api, screens)
    project.link(screens, testing)
    # The release follows testing by a day.
    project.link(testing, release, TaskDependency.Type.FINISH_TO_START, day)
    project.update()

    gantt = Gantt(project)
    gantt.setShowCriticalPath(True)

    form = Form("Plan", BorderLayout())
    form.add(BorderLayout.CENTER, gantt)
    form.show()
    # end::gantt-first[]
