# Python twin of messaging-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log
from java.com.codename1.components import ConversationList
from java.com.codename1.messaging.providers.mail import MailAccount
from java.com.codename1.mail import MailServerSettings, SocketConnector
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::messaging-java-001[]
    imap = MailServerSettings("imap.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    smtp = MailServerSettings("smtp.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    account = MailAccount("work", imap, smtp, "sam@example.com", "Sam Rivera")

    inbox = Form("Inbox", BorderLayout())
    list_ = ConversationList()
    inbox.add(BorderLayout.CENTER, list_)

    def on_connected(connected):
        # Loads the inbox and keeps the rows current as mail arrives.
        list_.bind(account, None)

    account.connect().ready(on_connected)
    list_.addSelectionListener(lambda e: Log.p("Open " + list_.getSelected().getTitle()))
    inbox.show()
    # end::messaging-java-001[]
