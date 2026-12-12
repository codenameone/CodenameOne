# Python twin of chip-input.
from java.com.codename1.components import ChipInput
from java.com.codename1.io import Log
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::chip-input[]
    form = Form("Tags", BoxLayout.y())
    tags = ChipInput()
    tags.setHint("Add a tag")
    tags.setSeparators(", ")
    tags.addValue("design")
    tags.addActionListener(lambda e: Log.p("Tags: " + str(tags.getValues())))
    form.add(tags)
    form.show()
    # end::chip-input[]
