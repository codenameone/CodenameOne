# Python twin of messaging-java-005.
from java.com.codename1.messaging import (Capability, Conversation, ConversationKind,
                                          ConversationMessage, Direction, MessagePage,
                                          MessagingAccount, Participant)
from java.java.lang import System
from java.java.util import ArrayList, Arrays


# tag::messaging-java-005[]
class EchoAccount(MessagingAccount):
    def __init__(self):
        super().__init__("echo", Capability.HISTORY)
        self.echo = Conversation("echo", ConversationKind.DIRECT, "Echo")

    def doConnect(self):
        self.setSelf(Participant("me", "Me"))

    def doDisconnect(self):
        pass

    def doListConversations(self, folder):
        return Arrays.asList(self.echo)

    def doLoadMessages(self, c, olderCursor, limit):
        return MessagePage(ArrayList(), None)

    def doSend(self, c, draft):
        reply = ConversationMessage("r" + str(System.currentTimeMillis()),
                                    c.getId(), Participant("bot", "Echo"), Direction.INCOMING,
                                    draft.getText())
        self.fireMessageReceived(c, reply)
        sent = ConversationMessage("s" + str(System.currentTimeMillis()),
                                   c.getId(), self.getSelf(), Direction.OUTGOING, draft.getText())
        sent.setClientId(draft.getClientId())
        return sent
# end::messaging-java-005[]
