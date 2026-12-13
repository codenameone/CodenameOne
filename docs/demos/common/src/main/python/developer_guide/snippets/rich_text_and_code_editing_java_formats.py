# Python twin of rich-text-and-code-editing-java-formats (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import RichTextFormat


def snippet(editor):
    # tag::rich-text-and-code-editing-java-formats[]
    editor.setContent("# Release notes\n\nThis is **ready**.", RichTextFormat.MARKDOWN)
    editor.insertContent("{\\rtf1\\ansi {\\i pasted notes}}", RichTextFormat.RTF)
    editor.insertContent("== Details\n\n* Portable\n* Lightweight", RichTextFormat.ASCIIDOC)
    # end::rich-text-and-code-editing-java-formats[]
