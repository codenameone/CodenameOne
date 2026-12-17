# Python twin of layoutAnimations.
from java.com.codename1.ui import Button, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::layoutAnimations[]
    hi = Form("Layout Animations", BoxLayout(BoxLayout.Y_AXIS))
    fall = Button("Fall")  # <1>

    def fallAction(e):
        for i in range(10):
            b = Label("Label " + str(i))
            b.setWidth(fall.getWidth())
            b.setHeight(fall.getHeight())
            b.setY(-fall.getHeight())
            hi.add(b)
        hi.animateLayout(20000)  # <2>

    fall.addActionListener(fallAction)
    hi.add(fall)
    # end::layoutAnimations[]
