# Python twin of rearrangeableItems (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import MultiButton
from java.com.codename1.ui import Container, Form
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.java.util import Arrays, Collections


def snippet():
    # tag::rearrangeableItems[]
    hi = Form("Rearrangeable Items", BorderLayout())
    buttons = ["A Game of Thrones", "A Clash Of Kings", "A Storm Of Swords",
               "A Feast For Crows", "A Dance With Dragons", "The Winds of Winter", "A Dream of Spring"]

    box = Container(BoxLayout.y())
    box.setScrollableY(True)
    box.setDropTarget(True)
    got = Arrays.asList(buttons)
    Collections.shuffle(got)
    for current in got:
        mb = MultiButton(current)
        box.add(mb)
        mb.setDraggable(True)

    hi.add(BorderLayout.NORTH, "Arrange The Titles").add(BorderLayout.CENTER, box)
    hi.show()
    # end::rearrangeableItems[]
