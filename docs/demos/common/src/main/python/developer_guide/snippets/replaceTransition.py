# Python twin of replaceTransition.
from java.com.codename1.ui import Button, Form, Label
from java.com.codename1.ui.animations import CommonTransitions
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::replaceTransition[]
    hi = Form("Replace", BoxLayout(BoxLayout.Y_AXIS))
    replace = Button("Replace Pending")
    replaceDestiny = Label("Destination Replace")
    hi.add(replace)

    def swap(e):
        replace.getParent().replaceAndWait(replace, replaceDestiny,
                CommonTransitions.createCover(CommonTransitions.SLIDE_VERTICAL, True, 800))
        replaceDestiny.getParent().replaceAndWait(replaceDestiny, replace,
                CommonTransitions.createUncover(CommonTransitions.SLIDE_VERTICAL, True, 800))

    replace.addActionListener(swap)
    # end::replaceTransition[]
