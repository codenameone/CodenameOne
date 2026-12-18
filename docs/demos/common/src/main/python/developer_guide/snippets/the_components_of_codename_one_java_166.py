# Python twin of the-components-of-codename-one-java-166.
from java.com.codename1.ui import List
from java.com.codename1.ui.layouts import BorderLayout


def snippet(form):
    myList = List()
    # tag::the-components-of-codename-one-java-166[]
    form.setScrollable(False)
    form.setLayout(BorderLayout())
    form.add(BorderLayout.CENTER, myList)
    # end::the-components-of-codename-one-java-166[]
