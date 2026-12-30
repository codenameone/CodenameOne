# Python twin of code-editor-toggle.
from java.com.codename1.ui import CodeLineHighlight


# tag::code-editor-toggle[]
def toggle(editor, breakpoints, line):
    if line in breakpoints:
        breakpoints.remove(line)
    else:
        breakpoints.add(line)
    editor.setLineHighlights([CodeLineHighlight(at, at, 0xe53935) for at in sorted(breakpoints)])
# end::code-editor-toggle[]
