# Python twin of unlayoutAnimation.
from java.com.codename1.ui import Button, Form, Label
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::unlayoutAnimation[]
    hi = Form("Layout Animations", BoxLayout(BoxLayout.Y_AXIS))
    fall = Button("Fall")

    def fallAction(e):
        if hi.getContentPane().getComponentCount() == 1:
            fall.setText("Rise")
            for i in range(10):
                b = Label("Label " + str(i))
                b.setWidth(fall.getWidth())
                b.setHeight(fall.getHeight())
                b.setY(-fall.getHeight())
                hi.add(b)
            hi.animateLayout(20000)
        else:
            fall.setText("Fall")
            for i in range(1, hi.getContentPane().getComponentCount()):  # <1>
                c = hi.getContentPane().getComponentAt(i)
                c.setY(-fall.getHeight())  # <2>
            hi.animateUnlayoutAndWait(20000, 255)  # <3>
            hi.removeAll()  # <4>
            hi.add(fall)
            hi.revalidate()

    fall.addActionListener(fallAction)
    hi.add(fall)
    # end::unlayoutAnimation[]
