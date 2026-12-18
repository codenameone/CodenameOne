# Python twin of rich-text-and-code-editing-java-diagnostics (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CodeDiagnostic
from java.java.util import Arrays


def snippet(editor):
    # tag::rich-text-and-code-editing-java-diagnostics[]
    editor.setDiagnostics(Arrays.asList(
        CodeDiagnostic(6, 9, 6, 16, "Cannot resolve method prinln")
        .setSeverity(CodeDiagnostic.ERROR),
        CodeDiagnostic(3, 5, "Value is never read")
        .setSeverity(CodeDiagnostic.WARNING)))
    # end::rich-text-and-code-editing-java-diagnostics[]
