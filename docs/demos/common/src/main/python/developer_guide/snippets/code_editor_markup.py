# Python twin of code-editor-markup.
from java.com.codename1.ui import CodeEditor
from java.com.codename1.ui.editor import MarkupSyntax


def snippet():
    # tag::code-editor-markup[]
    source = ("= Release notes\n\nThe *grid* freezes rows.\n\n"
              "[source,java]\n----\ngrid.setFrozenRows(2);\n")
    MarkupSyntax.register()
    editor = CodeEditor(MarkupSyntax.ASCIIDOC, source)
    editor.setDiagnostics(MarkupSyntax.validate(source, MarkupSyntax.ASCIIDOC))
    # end::code-editor-markup[]
