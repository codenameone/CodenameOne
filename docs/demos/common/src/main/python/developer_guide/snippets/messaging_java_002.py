# Python twin of messaging-java-002 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.components import MailComposer, MailReader
from java.com.codename1.messaging import Conversation, ConversationKind
from java.com.codename1.messaging.providers.mail import MailAccount
from java.com.codename1.mail import MailServerSettings, SocketConnector
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::messaging-java-002[]
    imap = MailServerSettings("imap.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    smtp = MailServerSettings("smtp.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    account = MailAccount("work", imap, smtp, "sam@example.com", "Sam Rivera")
    thread = Conversation("INBOX\nlunch", ConversationKind.MAIL_THREAD, "Lunch on Friday")

    def on_page(page):
        messages = page.getMessages()
        latest = messages.get(messages.size() - 1)
        reader = MailReader()
        reader.setMessage(latest)
        f = Form(thread.getTitle(), BorderLayout())
        f.add(BorderLayout.CENTER, reader)

        def on_reply(e):
            composer = MailComposer()
            if reader.getReplyKind() == MailReader.ReplyKind.FORWARD:
                composer.forward(latest)
            else:
                composer.replyTo(latest, reader.getReplyKind() == MailReader.ReplyKind.REPLY_ALL)
            composer.addSendListener(lambda send: account.send(thread, composer.getDraft()))
            reply = Form("Reply", BorderLayout())
            reply.add(BorderLayout.CENTER, composer)
            reply.show()

        reader.addReplyListener(on_reply)
        f.show()

    account.loadMessages(thread, None, 50).ready(on_page)
    # end::messaging-java-002[]
