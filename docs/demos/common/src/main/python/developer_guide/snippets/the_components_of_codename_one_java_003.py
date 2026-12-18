# Python twin of the-components-of-codename-one-java-003.
from java.com.codename1.ui import Button, Container, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout


def snippet():
    # tag::the-components-of-codename-one-java-003[]
    form = Form(BorderLayout())

    bottomBar = Container(BoxLayout.x())
    bottomBar.setSafeArea(True)
    bottomBar.addAll(Button("Home"), Button("Search"), Button("Profile"))

    form.add(BorderLayout.SOUTH, bottomBar)
    form.show()
    # end::the-components-of-codename-one-java-003[]
