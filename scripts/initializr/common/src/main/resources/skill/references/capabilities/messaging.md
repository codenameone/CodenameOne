# com.codename1.messaging

Public API in `com.codename1.messaging` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Attachment |  | com.codename1.messaging.Attachment | A file carried by a ChatEntry: a picture in a chat, a mail attachment, a file shared in a channel. | 
Capability |  | com.codename1.messaging.Capability | Something a MessagingAccount can do beyond listing, reading and sending, so an app shows only the controls that work. | 
ChatEntry |  | com.codename1.messaging.ChatEntry | One item of a conversation as a chat view shows it: a chat message, an email, a channel post, an AI turn. | 
com.codename1.messaging |  | com.codename1.messaging | Messaging: one API for mail, chat services and AI conversations, plus the platform mail composer. | 
com.codename1.messaging.providers.mail |  | com.codename1.messaging.providers.mail | Email as a com.codename1.messaging.MessagingAccount: IMAP for the mailbox, SMTP for sending, messages grouped into threads. | 
com.codename1.messaging.support |  | com.codename1.messaging.support | A support chat for apps: users talk to an AI assistant and to people on the provider's team, in the style of an in-app help desk. | 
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
SupportAccount |  | com.codename1.messaging.support.SupportAccount | The user's side of a support chat, as a MessagingAccount with one conversation, so ChatView and MessagingBinding show it like any other. | 
SupportBot |  | com.codename1.messaging.support.SupportBot | The on-device support assistant: a model answering from a SupportKnowledge base, able to call the app's SupportTools, that hands the conversation to a person when it cannot help. | 
SupportChat | crisp, intercom, zendesk chat, helpdesk, help desk, live chat, support widget, customer support chat, in-app support, chat with support, contact support, crisp replacement, intercom alternative, website chat widget, prompt injection, prompt engineering protection, llm guardrails, jailbreak protection, office hours, quiet mode, away mode, satisfaction rating, csat, chat rating, proactive message, chat trigger, signed in chat, verified visitor | com.codename1.messaging.support.SupportChat | A ready-made support chat: a ChatView over a SupportAccount. | 
SupportConfig |  | com.codename1.messaging.support.SupportConfig | What a SupportChat talks to and how it introduces itself. | 
SupportInbox | support inbox, message center, agent inbox, helpdesk admin, customer service inbox, operator console, campaigns, broadcast message, newsletter, unsubscribe, support metrics, first response time, resolution time, support analytics | com.codename1.messaging.support.SupportInbox | The provider's message center: every user's support conversation, for an admin build of the app, over the backend's agent API. | 
SupportKnowledge | rag, retrieval augmented generation, help center search, faq search, bm25, knowledge base | com.codename1.messaging.support.SupportKnowledge | The help content the on-device assistant answers from: a small retrieval index of passages, searched by words. | 
SupportLauncher | chat bubble, floating chat button, chat launcher, crisp bubble, intercom messenger launcher, support bubble, help bubble, floating support widget, unread chat badge | com.codename1.messaging.support.SupportLauncher | The support chat as a floating bubble over the app's own forms, the way Crisp and Intercom put it on a web page. | 
SupportTool | in-app tools for ai, function calling support, agent actions | com.codename1.messaging.support.SupportTool | An action of the app the support assistant may take: look up an order, read the app version, attach the log, restore a purchase. | 
