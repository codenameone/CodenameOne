# Python twin of the-components-of-codename-one-java-172.
from java.com.codename1.ui import Label


def snippet():
    # tag::the-components-of-codename-one-java-172[]
    def getListCellRendererComponent(list, value, index, isSelected):
        l = Label(str(value))
        if isSelected:
            l.setFocus(True)
            l.getAllStyles().setBgTransparency(100)
        else:
            l.setFocus(False)
            l.getAllStyles().setBgTransparency(0)
        return l

    def getListFocusComponent(list):
        return None
    # end::the-components-of-codename-one-java-172[]
