# Python twin of miscellaneous-features-java-039.
from java.com.codename1.ui import Form


# tag::miscellaneous-features-java-039[]
class CursorForm(Form):
    def initComponent(self):
        super().initComponent()
        self.getComponentForm().setEnableCursors(True)
# end::miscellaneous-features-java-039[]
