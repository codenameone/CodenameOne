# Python twin of basics-java-022.
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, Component, Form, Label
from java.com.codename1.ui.table import TableLayout


def snippet():
    # tag::basics-java-022[]
    layout = TableLayout(4, 3)
    layout.setGrowHorizontally(True)
    hi = Form("Table Layout", layout)

    title = layout.createConstraint()
    title.setHorizontalSpan(3)
    title.setHorizontalAlign(Component.CENTER)
    hi.add(title, Label("Invoice"))

    hi.add(Label("Item"))
    hi.add(Label("Qty"))
    hi.add(Label("Total"))
    hi.add(Label("Design"))
    hi.add(Label("2"))
    hi.add(Label("$120"))

    notes = layout.createConstraint()
    notes.setHorizontalSpan(2)
    notes.setHeightPercentage(40)
    hi.add(notes, SpanLabel("Notes span two columns"))
    hi.add(Button("Pay"))

    hi.show()
    # end::basics-java-022[]
