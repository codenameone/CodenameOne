# Python twin of rich-text-and-code-editing-java-links (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import Display


def snippet(view):
    # tag::rich-text-and-code-editing-java-links[]
    view.addLinkListener(lambda e: Display.getInstance().execute(e.getSource()))
    # end::rich-text-and-code-editing-java-links[]
