# com.codename1.messaging

Public API in `com.codename1.messaging` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Attachment |  | com.codename1.messaging.Attachment | A file carried by a ChatEntry: a picture in a chat, a mail attachment, a file shared in a channel. | 
Capability |  | com.codename1.messaging.Capability | Something a MessagingAccount can do beyond listing, reading and sending, so an app shows only the controls that work. | 
ChatEntry |  | com.codename1.messaging.ChatEntry | One item of a conversation as a chat view shows it: a chat message, an email, a channel post, an AI turn. | 
com.codename1.messaging |  | com.codename1.messaging | Messaging: one API for mail, chat services and AI conversations, plus the platform mail composer. | 
com.codename1.messaging.providers.mail |  | com.codename1.messaging.providers.mail | Email as a com.codename1.messaging.MessagingAccount: IMAP for the mailbox, SMTP for sending, messages grouped into threads. | 
Conversation |  | com.codename1.messaging.Conversation | A thread of messages: a chat with someone, a group, a channel, a mail thread, an AI session. | 
ConversationKind |  | com.codename1.messaging.ConversationKind | What sort of Conversation it is, which decides how a list shows it. | 
ConversationMessage |  | com.codename1.messaging.ConversationMessage | The ChatEntry messaging accounts produce: a chat message, a mail, a post. | 
DeliveryStatus |  | com.codename1.messaging.DeliveryStatus | How far an outgoing ChatEntry has got. | 
Direction |  | com.codename1.messaging.Direction | Which way a ChatEntry travelled, which decides where a chat view puts it. | 
Draft |  | com.codename1.messaging.Draft | What the user wants to send. | 
Folder |  | com.codename1.messaging.Folder | A mail folder (an IMAP mailbox) or a section of a chat service. | 
FolderRole |  | com.codename1.messaging.FolderRole | The special purpose of a Folder, so an app can find the inbox or the sent folder whatever the server calls it. | 
MailAccount |  | com.codename1.messaging.providers.mail.MailAccount | An email account: an IMAP mailbox to read and an SMTP server to send through. | 
Message | send email, send SMS, mailto, compose email, MFMailComposeViewController, Intent.ACTION_SEND | com.codename1.messaging.Message | Represents a message to be sent using underlying platform e-mail client or the cloud. | 
MessagePage |  | com.codename1.messaging.MessagePage | One page of a conversation's history, oldest first, with the cursor that fetches the page before it. | 
MessageStore |  | com.codename1.messaging.MessageStore | A local copy of an account's messages, and the queue of what it has yet to send. | 
MessagingAccount |  | com.codename1.messaging.MessagingAccount | One signed-in account on a messaging service: a mailbox, a Matrix or XMPP login, an IRC network, a Slack workspace, an AI model. | 
MessagingEvent |  | com.codename1.messaging.MessagingEvent | Something a MessagingAccount reports as it happens. | 
MessagingListener |  | com.codename1.messaging.MessagingListener | Receives what a MessagingAccount reports. | 
Participant |  | com.codename1.messaging.Participant | A person, bot or address taking part in a Conversation: an email address, a Matrix user, an XMPP JID, an IRC nick, a Slack member. | 
Presence |  | com.codename1.messaging.Presence | A participant's availability, where the service reports one. | 
Reaction |  | com.codename1.messaging.Reaction | One emoji reaction on a ChatEntry, with how many people chose it. | 
