# Python twin of the-components-of-codename-one-java-115 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.ui import Form, RichTextArea
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-115[]
    hi = Form("Compose", BorderLayout())
    editor = RichTextArea()
    editor.setPlaceholder("Write something...")
    editor.setHtml("<h2>Trip itinerary</h2><p>Meet at the <b>main lobby</b>.</p>")

    tb = hi.getToolbar()
    tb.addCommandToRightBar("B", None, lambda e: editor.bold())
    tb.addCommandToRightBar("I", None, lambda e: editor.italic())
    tb.addCommandToRightBar("List", None, lambda e: editor.insertUnorderedList())
    tb.addCommandToRightBar("Save", None,
                            lambda e: editor.getHtml(lambda html: Log.p("User wrote: " + html)))

    hi.add(BorderLayout.CENTER, editor)
    hi.show()
    # end::the-components-of-codename-one-java-115[]
