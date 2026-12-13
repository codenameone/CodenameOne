# Python twin of rich-text-and-code-editing-java-highlighter (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CodeEditor
from java.com.codename1.ui.editor import SyntaxHighlightResult, SyntaxToken
from java.java.util import ArrayList


def snippet():
    # tag::rich-text-and-code-editing-java-highlighter[]
    def properties(line, state):
        tokens = ArrayList()
        equals = line.indexOf("=")
        if equals > 0:
            tokens.add(SyntaxToken(0, equals, SyntaxToken.PROPERTY, 0x005cc5, 0x9cdcfe))
        return SyntaxHighlightResult(tokens, 0)
    CodeEditor.registerSyntaxHighlighter("properties", properties)

    editor = CodeEditor("properties", "accent=#0a66c2")
    # end::rich-text-and-code-editing-java-highlighter[]
