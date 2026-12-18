# Python twin of chips.
from java.com.codename1.components import Chip
from java.com.codename1.io import Log
from java.com.codename1.ui import Container, Form
from java.com.codename1.ui.layouts import BoxLayout, FlowLayout


def snippet():
    # tag::chips[]
    form = Form("Chips", BoxLayout.y())
    filters = Container(FlowLayout())
    unread = Chip("Unread").setSelectable(True)
    unread.addActionListener(lambda e: Log.p("Unread filter: " + str(unread.isSelected())))
    travel = Chip("Travel").setRemovable(True)
    travel.addRemoveListener(lambda e: filters.removeComponent(travel))
    filters.add(unread).add(travel)
    form.add(filters)
    form.show()
    # end::chips[]
