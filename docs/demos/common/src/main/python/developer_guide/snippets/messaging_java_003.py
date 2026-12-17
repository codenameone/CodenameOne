# Python twin of messaging-java-003 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.components import ChatView, MessagingBinding
from java.com.codename1.messaging import Conversation, ConversationKind
from java.com.codename1.messaging.providers.mail import MailAccount
from java.com.codename1.mail import MailServerSettings, SocketConnector
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::messaging-java-003[]
    imap = MailServerSettings("imap.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    smtp = MailServerSettings("smtp.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    account = MailAccount("work", imap, smtp, "sam@example.com", "Sam Rivera")
    conversation = Conversation("INBOX\nlunch", ConversationKind.MAIL_THREAD, "Lunch on Friday")
    chat = ChatView()
    chat.setMaxRows(200)
    MessagingBinding.bind(chat, account, conversation)

    def on_attachment(e):
        a = chat.getSelectedAttachment()
        account.downloadAttachment(a).ready(
                lambda bytes_: Log.p(a.getName() + ": " + str(bytes_.length) + " bytes"))

    chat.addAttachmentListener(on_attachment)
    f = Form(conversation.getTitle(), BorderLayout())
    f.add(BorderLayout.CENTER, chat)
    f.show()
    # end::messaging-java-003[]
