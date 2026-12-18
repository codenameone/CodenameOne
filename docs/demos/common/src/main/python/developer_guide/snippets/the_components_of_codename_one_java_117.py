# Python twin of the-components-of-codename-one-java-117 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CodeEditor, Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::the-components-of-codename-one-java-117[]
    hi = Form("Editor", BorderLayout())
    editor = CodeEditor()
    editor.setLanguage("java")
    editor.setTheme("light")          # or "dark"
    editor.setShowLineNumbers(True)
    editor.setText("public class Main {\n\n}")
    hi.add(BorderLayout.CENTER, editor)
    hi.show()
    # end::the-components-of-codename-one-java-117[]
