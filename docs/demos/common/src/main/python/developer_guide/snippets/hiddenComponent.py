# Python twin of hiddenComponent.
from java.com.codename1.ui import Button


def snippet():
    # tag::hiddenComponent[]
    toHide = Button("Will Be Hidden")
    hide = Button("Hide It")

    def hideAction(e):
        hide.setEnabled(False)
        t: bool = not toHide.isHidden()
        toHide.setHidden(t)
        toHide.getParent().animateLayoutAndWait(200)
        toHide.setVisible(not t)
        hide.setEnabled(True)

    hide.addActionListener(hideAction)
    # end::hiddenComponent[]
