# Python twin of code-editor-breakpoints.
from java.com.codename1.ui import CodeEditor


def snippet(PROGRAM, toggle):
    # tag::code-editor-breakpoints[]
    editor = CodeEditor("python", PROGRAM)
    breakpoints = set()
    editor.addBreakpointListener(lambda e: toggle(editor, breakpoints, e.getKeyEvent()))
    # end::code-editor-breakpoints[]
