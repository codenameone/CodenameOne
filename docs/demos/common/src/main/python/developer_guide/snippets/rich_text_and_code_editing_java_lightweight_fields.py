# Python twin of rich-text-and-code-editing-java-lightweight-fields (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import EditField, TextArea


def snippet():
    # tag::rich-text-and-code-editing-java-lightweight-fields[]
    title = EditField("", "Title", TextArea.ANY)
    title.setSingleLineTextArea(True)
    title.setColumns(80)

    notes = EditField()
    notes.setSingleLineTextArea(False)
    notes.setRows(5)
    notes.setColumns(30)
    # end::rich-text-and-code-editing-java-lightweight-fields[]
