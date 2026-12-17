# Python twin of messaging-java-004 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ChatView
from java.com.codename1.messaging import Conversation, ConversationKind, Draft, MessageStore
from java.com.codename1.messaging.providers.mail import MailAccount
from java.com.codename1.mail import MailServerSettings, SocketConnector
from java.com.codename1.orm import EntityManager


def snippet():
    # tag::messaging-java-004[]
    imap = MailServerSettings("imap.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    smtp = MailServerSettings("smtp.example.com", SocketConnector()).setCredentials("sam@example.com", "app-password")
    account = MailAccount("work", imap, smtp, "sam@example.com", "Sam Rivera")
    conversation = Conversation("INBOX\nlunch", ConversationKind.MAIL_THREAD, "Lunch on Friday")
    chat = ChatView()
    session = EntityManager.open("messages.db").openSession()
    store = MessageStore.open(session, account.getName())
    # Shown at once, sent when there is a connection, retried until then.
    pending = store.queue(conversation, account.getSelf(), Draft("On my way"))
    chat.addMessage(pending)
    store.flush(account)
    # end::messaging-java-004[]
