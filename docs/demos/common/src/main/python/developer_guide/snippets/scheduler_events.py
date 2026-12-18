# Python twin of scheduler-events.
from java.com.codename1.scheduling import DefaultScheduleModel, ScheduleItem
from java.com.codename1.ui import Dialog, Form
from java.com.codename1.ui.layouts import BorderLayout
from java.com.codename1.ui.scheduler import Scheduler, SchedulerAdapter
from java.java.lang import System


# tag::scheduler-events[]
class _BookingEvents(SchedulerAdapter):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def itemOpened(self, s, item):
        Dialog.show(item.getTitle(), s.formatRange(item.getStart(), item.getEnd()), "OK", None)

    def rangeSelected(self, s, start, end, resourceId):
        self.model.addItem(ScheduleItem("new-" + str(start), "New booking", start, end)
                           .setResourceId(resourceId))
        s.refresh()

    def itemChanging(self, s, item, start, end, resourceId):
        # Nothing is moved into the past.
        return start >= System.currentTimeMillis()


def show_bookings():
    model = DefaultScheduleModel()
    # The application shows its own editor for a new item, so the model
    # does not make one by itself.
    model.setCreationEnabled(False)

    scheduler = Scheduler(model)
    scheduler.setSnapMinutes(15)
    scheduler.addSchedulerListener(_BookingEvents(model))

    form = Form("Bookings", BorderLayout())
    form.add(BorderLayout.CENTER, scheduler)
    form.show()
# end::scheduler-events[]
