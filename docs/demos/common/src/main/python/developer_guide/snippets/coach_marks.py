# Python twin of coach-marks.
from java.com.codename1.components import CoachMarks
from java.com.codename1.ui import Button, Form
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout


def snippet():
    # tag::coach-marks[]
    form = Form("Orders", BoxLayout.y())
    search = Button("Search")
    filter = Button("Filter")
    add = Button("New order")
    form.add(FlowLayout.encloseIn(search, filter, add))
    form.show()
    (CoachMarks(form)
            .add(search, "Search", "Find any order by number or name.")
            .add(filter, "Filters", "Narrow the list to what is still open.")
            .add(add, "New order", "Start an order from here.")
            .setOnFinish(lambda: form.getContentPane().requestFocus())
            .show())
    # end::coach-marks[]
