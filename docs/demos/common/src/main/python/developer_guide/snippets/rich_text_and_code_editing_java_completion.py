# Python twin of rich-text-and-code-editing-java-completion (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import CodeCompletion
from java.java.util import ArrayList


def snippet(editor):
    # tag::rich-text-and-code-editing-java-completion[]
    def provider(sourceEditor, code, cursor, results):
        proposals = ArrayList()
        proposals.add(CodeCompletion("println(String value)", "println()")
                      .setType("method")
                      .setDetail("void"))
        proposals.add(CodeCompletion("private").setType("keyword"))
        results.onSucess(proposals)
    editor.setCompletionProvider(provider)
    # end::rich-text-and-code-editing-java-completion[]
