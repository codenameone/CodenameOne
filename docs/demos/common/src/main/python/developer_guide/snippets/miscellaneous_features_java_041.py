# Python twin of miscellaneous-features-java-041 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.messaging import Message
from java.com.codename1.ui import Display


def snippet(textAttachmentUri, imageAttachmentUri):
    # tag::miscellaneous-features-java-041[]
    m = Message("Body of message")
    m.getAttachments().put(textAttachmentUri, "text/plain")
    m.getAttachments().put(imageAttachmentUri, "image/png")
    Display.getInstance().sendMessage(["someone@gmail.com"], "Subject of message", m)
    # end::miscellaneous-features-java-041[]
