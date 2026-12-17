# Python twin of miscellaneous-features-java-030.
from java.com.codename1.ui import Button, Container, TextArea
from java.com.codename1.ui.events import ActionListener
from java.com.codename1.ui.layouts import BorderLayout


# tag::miscellaneous-features-java-030[]
class SpanButton(Container):
    def __init__(self, txt):
        super().__init__()
        self.setUIID("Button")
        self.setLayout(BorderLayout())
        self.text = TextArea(self.getUIManager().localize(txt, txt))
        self.text.setUIID("Button")
        self.text.setEditable(False)
        self.text.setFocusable(False)
        self.actualButton = Button()
        self.addComponent(BorderLayout.WEST, self.actualButton)
        self.addComponent(BorderLayout.CENTER, self.text)
        self.setLeadComponent(self.actualButton)

    def setText(self, t):
        self.text.setText(self.getUIManager().localize(t, t))

    def setIcon(self, i):
        self.actualButton.setIcon(i)

    def getText(self):
        return self.text.getText()

    def getIcon(self):
        return self.actualButton.getIcon()

    def addActionListener(self, l):
        self.actualButton.addActionListener(l)

    def removeActionListener(self, l):
        self.actualButton.removeActionListener(l)
# end::miscellaneous-features-java-030[]
