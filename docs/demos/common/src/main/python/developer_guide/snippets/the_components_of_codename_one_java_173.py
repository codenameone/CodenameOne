# Python twin of the-components-of-codename-one-java-173.
from java.com.codename1.ui import Label
from java.com.codename1.ui.list import ListCellRenderer


# tag::the-components-of-codename-one-java-173[]
class MyRenderer(Label, ListCellRenderer):
    def __init__(self):
        super().__init__()

    def getListCellRendererComponent(self, list, value, index, isSelected):
        self.setText(str(value))
        if isSelected:
            self.setFocus(True)
            self.getAllStyles().setBgTransparency(100)
        else:
            self.setFocus(False)
            self.getAllStyles().setBgTransparency(0)
        return self

    def getListFocusComponent(self, list):
        # this renderer highlights the selected row itself, and returning the
        # rubber stamp would draw the focus overlay with the last row's text
        return None
# end::the-components-of-codename-one-java-173[]
