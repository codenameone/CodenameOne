---
title: "Mail, Chat and an AI Assistant in Your App With One API"
slug: mail-chat-and-ai-in-one-api
url: /blog/mail-chat-and-ai-in-one-api/
date: '2026-12-12'
author: Shai Almog
description: "com.codename1.messaging is one model for email, chat and AI conversations, with ready components for the inbox, the chat thread, the mail reader and the composer. IMAP, SMTP and POP3 run in core over TLS, history works offline, and a new service is one provider class."
feed_html: "<img src=\"https://www.codenameone.com/blog/mail-chat-and-ai-in-one-api.jpg\" alt=\"Mail, chat and AI in one API\" /> One messaging model for email, chat and AI, with an inbox, a chat view, a mail reader and a composer ready to drop in."
series: ["release-2026-12-11"]
---

![Mail, chat and AI in one API](/blog/mail-chat-and-ai-in-one-api.jpg)

Sooner or later your app needs to talk to people. It might be a support inbox in a field service app, a team chat in a project tracker, order emails your users read without leaving, or an AI assistant that answers in the same thread as the humans.

Each of those usually means a different SDK, a different data model and another chat screen you build from scratch. The chat screen alone is a week: day separators, avatars that show once per run of messages, quoted replies, reactions, read ticks, loading history as the user scrolls up, and a list that doesn't choke at ten thousand messages.

This week Codename One got one API for all of it.

## One model, any service

`com.codename1.messaging` splits the problem in three. A provider connects to a service. A common model describes what it says. Components show that model, and they don't care which provider filled it.

{{< mermaid >}}
flowchart LR
    M[MailAccount<br/>IMAP + SMTP] --> A[MessagingAccount]
    L[LlmAccount<br/>an AI model] --> A
    Y[Your provider] --> A
    A --> CL[ConversationList]
    A --> CV[ChatView]
    A --> MR[MailReader]
    A --> MC[MailComposer]
    A --> S[(MessageStore<br/>offline history)]
{{< /mermaid >}}

The model is plain classes: `Conversation`, `ConversationMessage`, `Participant`, `Attachment`, `Reaction`, `Folder` and `Draft`. Every account method returns an `AsyncResource`, the network work runs on the account's own thread, and events reach your listeners on the EDT, so you never block the UI and never touch it from the wrong thread.

## An inbox in a dozen lines

`MailAccount` reads a mailbox over IMAP and sends through SMTP:

```java {class="cn1-no-try"}
MailServerSettings imap = new MailServerSettings("imap.example.com",
        new SocketConnector()).setCredentials("sam@example.com", "app-password");
MailServerSettings smtp = new MailServerSettings("smtp.example.com",
        new SocketConnector()).setCredentials("sam@example.com", "app-password");
MailAccount account = new MailAccount("work", imap, smtp, "sam@example.com",
        "Sam Rivera");

Form inbox = new Form("Inbox", new BorderLayout());
ConversationList list = new ConversationList();
inbox.add(BorderLayout.CENTER, list);
account.connect().ready(connected -> list.bind(account, null));
list.addSelectionListener(e -> Log.p("Open " + list.getSelected().getTitle()));
inbox.show();
```

That's a working inbox that keeps itself current as mail arrives:

![An inbox rendered by ConversationList with avatars, subjects, previews and unread counts](/blog/media-1211/messaging-inbox.png)

TLS is the default, and a password never goes over an unencrypted connection unless you say so explicitly. For Gmail and Outlook, pass an OAuth token with `setAccessToken(user, token)` instead of a password.

The mail code lives in core, and the Codename One backend compiles the very same classes. So the code that reads mail on the phone also sends your server's notification mail, with one set of bugs to fix instead of two.

## Reading, replying and forwarding

`MailReader` shows one mail. HTML bodies render in a locked-down browser where scripts never run and remote images load only after `setLoadRemoteImages(true)`, because a remote image tells the sender you opened the mail. `MailComposer` writes the reply, quoting the original and threading with it:

```java {class="cn1-no-try"}
reader.addReplyListener(e -> {
    MailComposer composer = new MailComposer();
    if (reader.getReplyKind() == MailReader.ReplyKind.FORWARD) {
        composer.forward(latest);
    } else {
        composer.replyTo(latest, reader.getReplyKind() == MailReader.ReplyKind.REPLY_ALL);
    }
    composer.addSendListener(send -> account.send(thread, composer.getDraft()));
    Form reply = new Form("Reply", new BorderLayout());
    reply.add(BorderLayout.CENTER, composer);
    reply.show();
});
```

Recipients are chips with names from the address book you supply, an invalid address is marked so the user can fix it, and attachments are chips too.

{{< guide-block >}}
<div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,220px),1fr));gap:16px;margin:24px 0">
<img src="/blog/media-1211/messaging-mail-reader.png" alt="MailReader showing the sender, recipients, subject, body and two attachments" loading="lazy" style="width:100%;height:auto" />
<img src="/blog/media-1211/messaging-mail-composer.png" alt="MailComposer replying to all with recipient chips, the quoted original and an attachment" loading="lazy" style="width:100%;height:auto" />
</div>
{{< /guide-block >}}

## The chat screen you don't have to build

`ChatView` shows one conversation, and `MessagingBinding` wires it to any account:

```java {class="cn1-no-try"}
ChatView chat = new ChatView();
chat.setMaxRows(200);
MessagingBinding.bind(chat, account, conversation);
```

The binding loads the newest page of history, appends what arrives, applies edits, reactions and read receipts as they happen, sends what the user types and loads older history when the reader scrolls to the top. A long press or a right click opens the actions the service supports: copy, reactions and delete for your own messages.

![A group chat with a day separator, names and avatars, a quoted reply, a reaction and read ticks](/blog/media-1211/messaging-chat.png)

`setMaxRows(200)` is what keeps a long conversation fast. Only that many bubbles exist at once. Older ones are released as new messages arrive and rebuilt when the reader scrolls back, so a thread with years of history costs the same memory as one with a week.

## AI is just another account

`LlmAccount` wraps an AI model as a `MessagingAccount`. Send a draft and the model's reply streams into the same `ChatView`, growing as the text arrives, with images in the draft going to the model as image parts. So your support inbox can list a human agent's thread and the AI assistant's thread side by side, in the same list, with the same components. When the app only needs a single chat with a model, `LlmChatBinding` wires one `ChatView` to it directly.

## Offline, and it never sends twice

People write messages in elevators and on the subway. `MessageStore` keeps history in your app's database through the ORM, with paging and search, and queues what's written offline:

```java {class="cn1-no-try"}
Session session = EntityManager.open("messages.db").openSession();
MessageStore store = MessageStore.open(session, account.getName());
ConversationMessage pending = store.queue(conversation, account.getSelf(),
        new Draft("On my way"));
chat.addMessage(pending);
store.flush(account);
```

The message shows up immediately, survives a restart, and goes out when the connection returns. When the service echoes it back, the store and the view match the echo to the pending copy, so it never appears twice.

## Your own service is one class

Slack, Matrix, your own WebSocket server, a customer support desk: a provider is a subclass of `MessagingAccount`. Implement `doConnect`, `doDisconnect`, `doListConversations`, `doLoadMessages` and `doSend`, report incoming messages with `fireMessageReceived`, and every component above works with it. The `do` methods run on the account's worker thread, so they can block on the network as much as they like.

An account advertises what its service can do, so the UI adapts. Check `account.supports(Capability.REACTIONS)` before you show a reaction button, and the default menus already do that for you.

## Where it runs

Mail and the socket providers run on iOS, Android, the desktop ports and the simulator, over the new `Socket.connectSecure` TLS sockets. Browsers don't allow raw sockets, so in the JavaScript port reach mail through an HTTP service, and the same goes for a watch app, since Apple keeps raw sockets on watchOS for audio streaming and VoIP apps. A provider built on HTTP or WebSockets works everywhere.

The developer guide's [Messaging chapter](/developer-guide/#messaging-section) has the full reference, including POP3 and polling intervals. Tomorrow: {{< post-link path="/blog/settings-screen-from-one-class" text="your settings screen from one annotated class" >}}.
