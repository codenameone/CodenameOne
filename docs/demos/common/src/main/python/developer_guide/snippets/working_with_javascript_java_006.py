# Python twin of working-with-javascript-java-006 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CN, CheckBox, Form
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::working-with-javascript-java-006[]
    f = Form("Test Before Unload", BoxLayout.y())
    enableBeforeUnload = CheckBox("Enable Before Unload")
    enableBeforeUnload.setSelected(True)

    def on_toggle(e):
        if enableBeforeUnload.isSelected():
            CN.setProperty("platformHint.javascript.beforeUnloadMessage", "Are you sure you want to leave this page?  It might be bad")
        else:
            CN.setProperty("platformHint.javascript.beforeUnloadMessage", None)

    enableBeforeUnload.addActionListener(on_toggle)
    f.add(enableBeforeUnload)
    f.show()
    # end::working-with-javascript-java-006[]
