# Python twin of the-components-of-codename-one-java-174.
from java.com.codename1.ui import Container, Font, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.list import ListCellRenderer


# tag::the-components-of-codename-one-java-174[]
class ContactsRenderer(Container, ListCellRenderer):
    def __init__(self):
        super().__init__(BorderLayout())
        self.nameLabel = Label("")
        self.emailLabel = Label("")
        self.picLabel = Label("")
        self.focusLabel = Label("")

        self.addComponent(BorderLayout.WEST, self.picLabel)
        cnt = Container(BoxLayout(BoxLayout.Y_AXIS))
        self.nameLabel.getAllStyles().setBgTransparency(0)
        self.nameLabel.getAllStyles().setFont(Font.createTrueTypeFont("native:MainBold"))
        self.emailLabel.getAllStyles().setBgTransparency(0)
        cnt.addComponent(self.nameLabel)
        cnt.addComponent(self.emailLabel)
        self.addComponent(BorderLayout.CENTER, cnt)

        self.focusLabel.getStyle().setBgTransparency(100)

    def getListCellRendererComponent(self, list, value, index, isSelected):
        # value is a Contact
        person = value
        self.nameLabel.setText(person.getDisplayName())
        self.emailLabel.setText(person.getPrimaryEmail())
        self.picLabel.setIcon(person.getPhoto())
        return self

    def getListFocusComponent(self, list):
        return self.focusLabel
# end::the-components-of-codename-one-java-174[]
