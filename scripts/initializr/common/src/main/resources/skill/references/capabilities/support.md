# com.codename1.support

Public API in `com.codename1.support` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.support |  | com.codename1.support | A support chat for apps: users talk to an AI assistant and to people on the provider's team, in the style of an in-app help desk. | 
SupportAccount |  | com.codename1.support.SupportAccount | The user's side of a support chat, as a MessagingAccount with one conversation, so ChatView and MessagingBinding show it like any other. | 
SupportBot |  | com.codename1.support.SupportBot | The on-device support assistant: a model answering from a SupportKnowledge base, able to call the app's SupportTools, that hands the conversation to a person when it cannot help. | 
SupportChat | crisp, intercom, zendesk chat, helpdesk, help desk, live chat, support widget, customer support chat, in-app support, chat with support, contact support, crisp replacement, intercom alternative, website chat widget, prompt injection, prompt engineering protection, llm guardrails, jailbreak protection, office hours, quiet mode, away mode, satisfaction rating, csat, chat rating, proactive message, chat trigger, signed in chat, verified visitor | com.codename1.support.SupportChat | A ready-made support chat: a ChatView over a SupportAccount. | 
SupportConfig |  | com.codename1.support.SupportConfig | What a SupportChat talks to and how it introduces itself. | 
SupportInbox | support inbox, message center, agent inbox, helpdesk admin, customer service inbox, operator console, campaigns, broadcast message, newsletter, unsubscribe, support metrics, first response time, resolution time, support analytics | com.codename1.support.SupportInbox | The provider's message center: every user's support conversation, for an admin build of the app, over the backend's agent API. | 
SupportKnowledge | rag, retrieval augmented generation, help center search, faq search, bm25, knowledge base | com.codename1.support.SupportKnowledge | The help content the on-device assistant answers from: a small retrieval index of passages, searched by words. | 
SupportLauncher | chat bubble, floating chat button, chat launcher, crisp bubble, intercom messenger launcher, support bubble, help bubble, floating support widget, unread chat badge | com.codename1.support.SupportLauncher | The support chat as a floating bubble over the app's own forms, the way Crisp and Intercom put it on a web page. | 
SupportTool | in-app tools for ai, function calling support, agent actions | com.codename1.support.SupportTool | An action of the app the support assistant may take: look up an order, read the app version, attach the log, restore a purchase. | 
