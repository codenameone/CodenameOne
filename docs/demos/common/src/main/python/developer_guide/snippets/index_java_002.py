# Python twin of index-java-002.
from java.com.codename1.io import Log, Preferences
from java.com.codename1.system import Lifecycle
from java.com.codename1.ui import Form, TextArea
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::index-java-002[]
    class HelloWorld(Lifecycle):
        def __init__(self):
            super().__init__()
            self.editor = None

        def init(self, context):
            super().init(context)                                 # <1>
            Log.p("app starting")

        def stop(self):
            self.saveDraft()                                      # <2>
            super().stop()

        def runApp(self):
            self.editor = TextArea(Preferences.get("draft", ""))  # <3>
            hi = Form("Hi World", BoxLayout.y())
            hi.add(self.editor)
            hi.show()

        def saveDraft(self):
            Preferences.set("draft", self.editor.getText())

    # end::index-java-002[]
    return HelloWorld
