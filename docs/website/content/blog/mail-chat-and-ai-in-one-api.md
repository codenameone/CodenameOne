---
title: "Mail, Chat, an AI Assistant and a Whole Social Network for Your App"
slug: mail-chat-and-ai-in-one-api
url: /blog/mail-chat-and-ai-in-one-api/
date: '2026-12-12'
author: Shai Almog
description: "com.codename1.messaging is one model for email, chat and AI conversations, with ready components for the inbox, the chat thread, the mail reader and the composer. IMAP, SMTP and POP3 run in core over TLS, history works offline, and a new service is one provider class. Plus Plaza, a complete social network template with four presets and a fold-aware feed."
feed_html: "<img src=\"https://www.codenameone.com/blog/mail-chat-and-ai-in-one-api.jpg\" alt=\"Mail, chat and AI in one API\" /> One messaging model for email, chat and AI, with an inbox, a chat view, a mail reader and a composer ready to drop in."
series: ["release-2026-12-11"]
---

![Mail, chat and AI in one API](/blog/mail-chat-and-ai-in-one-api.jpg)

Sooner or later your app needs to talk to people. It might be a support inbox in a field service app, a team chat in a project tracker, order emails your users read without leaving, or an AI assistant that answers in the same thread as the humans.

Each of those usually means a different SDK, a different data model and another chat screen you build from scratch. The chat screen alone is a week: day separators, avatars that show once per run of messages, quoted replies, reactions, read ticks, loading history as the user scrolls up, and a list that doesn't choke at ten thousand messages.

This week Codename One got one API for all of it, and a complete social network template, Plaza, for when the conversation goes public.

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

`ConversationList.bind` loads the folder and then follows the account's events. New mail moves its thread to the top and bumps the unread badge. While the folder loads you get placeholder rows, an empty folder gets an empty state, and an unread thread swipes open to mark it read. Mail is grouped into threads by the `References` and `In-Reply-To` headers, so a reply joins the thread it answers, exactly as it does in the mail client on your desktop.

TLS is the default, and a password never goes over an unencrypted connection unless you say so explicitly. For Gmail and Outlook, pass an OAuth token with `setAccessToken(user, token)` instead of a password.

## Server settings in full

`MailServerSettings` holds one server: the host, how to connect, the security mode and the credentials. Every setter returns the settings, so a real account reads as one expression per server:

```java {class="cn1-no-try"}
MailServerSettings imap = new MailServerSettings("imap.example.com", new SocketConnector())
        .setSecurity(MailServerSettings.Security.TLS)
        .setConnectTimeout(15000)
        .setReadTimeout(30000)
        .setMaxMessageSize(25 * 1024 * 1024)
        .setAccessToken("sam@example.com", oauthToken);
MailServerSettings smtp = new MailServerSettings("smtp.example.com", new SocketConnector())
        .setSecurity(MailServerSettings.Security.STARTTLS)
        .setAccessToken("sam@example.com", oauthToken);
MailAccount account = new MailAccount("work", imap, smtp, "sam@example.com", "Sam Rivera");
account.setPageSize(50);
account.setPollInterval(5 * 60 * 1000);
```

The security mode picks the port for you when you don't set one:

| Mode | What it does | IMAP | POP3 | SMTP |
| --- | --- | --- | --- | --- |
| `TLS` | Encrypted from the first byte | 993 | 995 | 465 |
| `STARTTLS` | Starts plain, upgrades, and fails if the server won't | 143 | 110 | 587 |
| `NONE` | Unencrypted, and credentials are refused unless you call `setAllowInsecureAuth(true)` | 143 | 110 | 587 |

The OAuth token comes from `com.codename1.io.Oauth2`, the same class you'd use for any other Google or Microsoft sign-in. `setMaxMessageSize` caps what a single fetch reads, so a mail with a 200 MB attachment can't take the app down with it.

The mail code lives in core, and the Codename One backend compiles the very same classes. So the code that reads mail on the phone also sends your server's notification mail, with one set of bugs to fix instead of two.

## Folders, and new mail without waiting

Passing `null` to `bind` shows the inbox. Every other folder comes from `listFolders`, and each `Folder` carries a `FolderRole` so you can find Sent, Drafts, Trash, Spam, and Archive without guessing what a given server calls them:

```java {class="cn1-no-try"}
account.listFolders().ready(folders -> {
    for (Folder f : folders) {
        if (f.getRole() == FolderRole.ARCHIVE) {
            list.bind(account, f);
        }
        Log.p(f.getName() + " has " + f.getUnreadCount() + " unread");
    }
});
```

While connected, `MailAccount` polls the inbox every two minutes. That's the floor, and you can do better. When your server sends a push notification that mail arrived, or when the app returns to the foreground, call `checkNow()` and the list updates in place:

```java {class="cn1-no-try"}
public void push(String value) {
    account.checkNow().ready(count -> Log.p(count + " new messages"));
}

public void start() {
    if (current != null) {
        current.show();
        account.checkNow();
        return;
    }
    // ...
}
```

{{< mermaid >}}
sequenceDiagram
    participant S as Your server
    participant P as Push service
    participant A as Your app
    participant I as IMAP server
    S->>P: New mail for this user
    P->>A: push(value)
    A->>I: checkNow()
    I-->>A: New messages
    A->>A: ConversationList moves the thread to the top
{{< /mermaid >}}

The push carries no mail content at all. It's a nudge, and the app fetches the mail itself over TLS, so nothing private passes through the push provider.

## Listening to the account directly

The components listen to the account for you, but you can listen too. A `MessagingListener` sees every event the account fires, on the EDT:

```java {class="cn1-no-try"}
account.addListener(e -> {
    switch (e.getType()) {
        case MESSAGE_RECEIVED:
            ToastBar.showInfoMessage("New mail from "
                    + e.getMessage().getSender().getDisplayName());
            break;
        case CONNECTION:
            Log.p("Account is now " + e.getState());
            break;
        default:
            break;
    }
});
```

| Event | When it fires |
| --- | --- |
| `MESSAGE_RECEIVED` | A new message arrived, or an AI reply started streaming |
| `MESSAGE_UPDATED` | A message was edited, reacted to, read, or grew as text streamed in |
| `MESSAGE_DELETED` | A message was removed |
| `CONVERSATION_UPDATED` | A thread's title, participants or unread count changed |
| `TYPING` | Someone started or stopped typing |
| `PRESENCE` | Someone came online or went away |
| `CONNECTION` | The account connected, disconnected or failed |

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

## Attachments both ways

The paperclip in `MailComposer` calls your attach listener, and you decide where the file comes from: the gallery, the file system, or something the app generated. A `Draft` built in code takes attachments the same way, which is how an app emails a report without showing a composer at all:

```java {class="cn1-no-try"}
composer.setAddressBook(contacts);
composer.addAttachListener(e -> Display.getInstance().openGallery(pick -> {
    if (pick == null || pick.getSource() == null) {
        return;
    }
    String file = (String) pick.getSource();
    try (InputStream in = FileSystemStorage.getInstance().openInputStream(file)) {
        composer.addAttachment(new Attachment("photo.jpg", "image/jpeg", Util.readInputStream(in)));
    } catch (IOException err) {
        Log.e(err);
    }
}, Display.GALLERY_IMAGE));

byte[] pdf = Util.readInputStream(FileSystemStorage.getInstance().openInputStream(reportPath));
Draft report = new Draft("This week's numbers are attached.")
        .setSubject("Weekly report")
        .addTo(new Participant("ops@example.com", "Operations"))
        .addAttachment(new Attachment("report.pdf", "application/pdf", pdf));
account.send(thread, report);
```

Incoming attachments arrive on the message. Small ones carry their bytes, large ones carry a URL, and `downloadAttachment` fetches the content on the account's thread when the user actually taps the chip:

```java {class="cn1-no-try"}
reader.addAttachmentListener(e -> {
    Attachment a = reader.getSelectedAttachment();
    account.downloadAttachment(a).ready(bytes -> {
        // The sender picks the name, so keep only its last segment.
        String name = a.getName() == null ? "" : a.getName();
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        if (name.length() == 0 || name.equals(".") || name.equals("..")) {
            name = "attachment";
        }
        String path = FileSystemStorage.getInstance().getAppHomePath() + name;
        try (OutputStream out = FileSystemStorage.getInstance().openOutputStream(path)) {
            out.write(bytes);
        } catch (IOException err) {
            Log.e(err);
            return;
        }
        Display.getInstance().execute(path);
    });
});
```

Sent mail goes out with a proper `Message-ID` and is filed in the account's Sent folder. Deleting a message moves it to the trash, the way every mail user expects. Both need the folder roles, which the account learns from `account.listFolders()`, so call it once after connecting. Until it has run, the account doesn't file outgoing mail, and deleting a message removes it outright instead of moving it to the trash.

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

For messaging entries the view does what a chat app needs without being asked: a separator above the first message of each day, the sender's name and avatar beside the first of a run of messages, the quoted message a reply answers, images inline in the bubble and other files as buttons, reactions, the time, an edited mark, and delivery ticks on your own messages.

The long press menu is yours to replace. `setMessageCommands` hands you each entry and takes back the commands to show, so a support app can add "Escalate" next to Copy:

```java {class="cn1-no-try"}
chat.setMessageCommands(entry -> new Command[] {
    Command.create("Copy", null, e -> Display.getInstance().copyToClipboard(entry.getText())),
    Command.create("Escalate", null, e -> escalate(entry.getId())),
    Command.create("Thumbs up", null, e -> {
        if (entry instanceof ConversationMessage) {
            account.react((ConversationMessage) entry, "\uD83D\uDC4D", true);
        }
    })
});
```

The same binding works for any account. Here's what flows where once it's wired:

{{< mermaid >}}
sequenceDiagram
    participant U as User
    participant V as ChatView
    participant B as MessagingBinding
    participant A as MessagingAccount
    participant N as Service
    B->>A: loadMessages(newest page)
    A->>N: fetch history (worker thread)
    N-->>A: page
    A-->>V: bubbles (EDT)
    U->>V: types and sends
    V->>B: send
    B->>V: pending bubble
    B->>A: send(draft)
    A->>N: deliver
    N-->>A: accepted message
    A-->>V: pending bubble replaced, ticks shown
    U->>V: scrolls to the top
    B->>A: loadMessages(older cursor)
{{< /mermaid >}}

## AI is just another account

`LlmAccount` wraps an AI model as a `MessagingAccount`. It holds a single conversation. Send a draft and the model's reply arrives as a `MESSAGE_RECEIVED` event, then grows through `MESSAGE_UPDATED` events as the text streams in, so the bubble in `ChatView` fills in word by word. Images attached to the draft go to the model as image parts, which means "what's wrong with this invoice?" plus a photo just works.

```java {class="cn1-no-try"}
LlmClient client = LlmClient.anthropic(SecureStorage.getInstance().get("llm_key"));
ChatRequest base = ChatRequest.builder()
        .model(modelName)
        .addMessage(ChatMessage.system("You are the support assistant for Acme Field Service. "
                + "Answer in two sentences or less."))
        .build();
LlmAccount assistant = new LlmAccount("Assistant", client, base);

ChatView chat = new ChatView();
MessagingBinding.bind(chat, assistant, assistant.getConversation());
```

Because it's an account, the assistant's thread uses the same `ConversationList`, the same `MessageStore` and the same `ChatView` as your human threads. A `ConversationList` follows one account at a time, so a support screen that shows a human agent's threads and the assistant's thread puts two lists side by side, each bound to its own account, with no other UI code.

When the app only needs one screen that talks to a model, skip the account and wire the view straight to the client:

```java {class="cn1-no-try"}
ChatView view = new ChatView();
LlmChatBinding.bind(view, client, base);
```

The two are the same idea at different sizes:

| | `LlmChatBinding` | `LlmAccount` |
| --- | --- | --- |
| Wiring | One call on one `ChatView` | A full `MessagingAccount` |
| Shows up in `ConversationList` | No | Yes, in a list bound to it |
| Works with `MessageStore` | No | Yes |
| Streams replies into the bubble | Yes | Yes |
| Best for | A single assistant screen | An inbox that mixes people and AI |

The base request's messages are a fixed prefix. They lead every request ahead of the conversation, which makes them the place for the system prompt. The client is any of `LlmClient.openai`, `anthropic`, `gemini`, `ollama` for a model on your own machine, or `localOpenAiCompatible` for anything that speaks that protocol. The [AI chapter](/developer-guide/#ai-and-speech-section) covers the clients and tool calls.

## Offline, and it never shows twice

People write messages in elevators and on the subway. `MessageStore` keeps history in your app's database through the ORM, with paging and search, and queues what's written offline:

```java {class="cn1-no-try"}
Session session = EntityManager.open("messages.db").openSession();
MessageStore store = MessageStore.open(session, account.getName());
ConversationMessage pending = store.queue(conversation, account.getSelf(),
        new Draft("On my way"));
chat.addMessage(pending);
store.flush(account);
```

The message shows up immediately, survives a restart, and goes out on the next `flush` after the connection returns. Delivery is at least once: if the app dies after the server took the message but before the store removed it, the next `flush` sends it again with the same client id and `Message-ID`. When the service echoes it back, the store and the view match the echo to the pending copy by that id, so it never appears twice in your history. Whether the recipient sees a duplicate depends on the service; plain SMTP doesn't drop one.

The store is also your offline history and your search index. `load` pages through a conversation from the local database with a cursor, the same shape the network uses, and `search` looks through everything you've stored:

```java {class="cn1-no-try"}
MessagePage page = store.load(conversation.getId(), null, 50);
for (ConversationMessage m : store.search("invoice", 20)) {
    Log.p(m.getSubject() + ": " + m.getText());
}
Log.p(store.pendingCount() + " messages still waiting to go out");
```

{{< mermaid >}}
stateDiagram-v2
    [*] --> Pending: store.queue(draft)
    Pending --> Pending: offline or app restarted
    Pending --> Sent: store.flush(account) succeeds
    Sent --> Matched: service echoes it back
    Matched --> [*]: one bubble, never two
{{< /mermaid >}}

Nothing flushes on its own. Call `store.flush(account)` from a listener when the account reports `CONNECTED`, and again later for messages waiting on a retry.

## Your own service is one class

Slack, Matrix, your own WebSocket server, a customer support desk: a provider is a subclass of `MessagingAccount`. Implement `doConnect`, `doDisconnect`, `doListConversations`, `doLoadMessages` and `doSend`, report incoming messages with `fireMessageReceived`, and every component above works with it. The `do` methods run on the account's worker thread, so they can block on the network as much as they like.

Here's a complete provider. It echoes back whatever you send, which is exactly the skeleton a real chat backend fills in:

```java {class="cn1-no-try"}
class EchoAccount extends MessagingAccount {
    private final Conversation echo = new Conversation("echo", ConversationKind.DIRECT, "Echo");

    EchoAccount() {
        super("echo", Capability.HISTORY);
    }

    @Override
    protected void doConnect() {
        setSelf(new Participant("me", "Me"));
    }

    @Override
    protected void doDisconnect() {
    }

    @Override
    protected List<Conversation> doListConversations(Folder folder) {
        return Arrays.asList(echo);
    }

    @Override
    protected MessagePage doLoadMessages(Conversation c, String olderCursor, int limit) {
        return new MessagePage(new ArrayList<ConversationMessage>(), null);
    }

    @Override
    protected ConversationMessage doSend(Conversation c, Draft draft) {
        ConversationMessage reply = new ConversationMessage("r" + System.currentTimeMillis(),
                c.getId(), new Participant("bot", "Echo"), Direction.INCOMING, draft.getText());
        fireMessageReceived(c, reply);
        ConversationMessage sent = new ConversationMessage("s" + System.currentTimeMillis(),
                c.getId(), getSelf(), Direction.OUTGOING, draft.getText());
        sent.setClientId(draft.getClientId());
        return sent;
    }
}
```

Replace the bodies with calls to your REST or WebSocket API and you have a team chat. Copy the draft's client id onto the message the service accepted, because that's how the components swap the pending bubble for the real one. Then bind it like any other account:

```java {class="cn1-no-try"}
EchoAccount chatAccount = new EchoAccount();
chatAccount.connect().ready(ok ->
        chatAccount.listConversations(null).ready(convs ->
                MessagingBinding.bind(chat, chatAccount, convs.get(0))));
```

An account advertises what its service can do, so the UI adapts. Check `account.supports(Capability.REACTIONS)` before you show a reaction button, and the default menus already do that for you. A call the service can't handle fails with an `UnsupportedOperationException`, so you find out in testing.

| Capability | What it unlocks |
| --- | --- |
| `FOLDERS` | `listFolders` and folder-aware lists |
| `THREADS` | Threads inside a conversation |
| `REACTIONS` | `react` and the reaction menu |
| `EDIT` / `DELETE` | Editing and deleting sent messages |
| `RECEIPTS` / `TYPING` / `PRESENCE` | Read ticks, typing indicators and online state |
| `ATTACHMENTS` | Files in drafts and messages |
| `HISTORY` | Paging back through older messages |
| `LIVE_UPDATES` | Events pushed by the service instead of polled |

## The rest of the social app: Plaza

Messages are one half of how people talk to each other in an app. The other half is the public kind: a feed, posts, reactions, followers, and a moderator who keeps it civil. For that half there's now a full template. Plaza is a complete social network, the app and the backend in one Maven project, and you can generate it from the Initializr as the "Social network" template.

To be clear about what it is: Plaza is its own feed, not a wrapper around the messaging API above. It's the piece you add when your users should talk in public as well as in private.

{{< guide-block >}}
<video controls playsinline preload="metadata" poster="/blog/media-1211/plaza-fold.jpg" style="width:100%;max-width:640px;height:auto;display:block;margin:16px auto" aria-label="Plaza on a foldable, the feed and live activity on either side of the hinge"><source src="/blog/media-1211/plaza-fold.mp4" type="video/mp4"><a href="/blog/media-1211/plaza-fold.mp4">Download the Plaza foldable video</a>.</video>
{{< /guide-block >}}

### One network, four shapes

In Plaza, the kind of network is a setting. An administrator picks a preset in the network designer, changes any part of it from inside the app, and presses Publish. Every running client hears about the new version on its live channel and redraws within seconds. Nobody writes code or deploys anything.

| Preset | What the network is |
|---|---|
| Microblog | People follow each other one way and like and repost short posts |
| Friends | Both sides agree to a connection and posts reach only friends |
| Pin board | Pictures in a masonry grid, grouped into boards |
| Forum | Titled threads voted up and down, grouped into spaces |

That works because the whole network is one record, `NetworkDto`: its post types and their parts, how people connect, the reactions, comments, ordering, layout, visibility choices, moderation rules and look. `Presets` builds the four starting points. The client draws from the record alone. `PostView` draws the parts a post's type declares, `FeedView` lays posts out as the record says, and `ComposeForm` builds its fields from the chosen type. A new kind of network is a new preset or an administrator's afternoon, never a release.

The administrator's console also holds the dashboard, accounts, moderation history and a preview that draws sample posts the way the draft would.

### The feed and the conversation, either side of the hinge

Every act earns experience points, and when someone reacts to, answers or reposts your post, a notice slides in under your level bar. On a development server the demonstration members are awake: while you have the app open they like, answer and repost your newest posts every few seconds, so a demo feels like a busy network without a second phone.

On a tablet, a desktop window, or a foldable opened flat, the feed keeps its width and a live activity pane opens beside it. Tap a post or a notice and the conversation opens in that pane instead of a new screen. Half folded, the two panes sit on either side of the hinge.

![A foldable phone half folded with the feed on one side of the hinge and a conversation on the other](/blog/media-1211/plaza-fold-half.png)

`FeedForm` does this with the new `FoldLayout`: the feed is the primary pane and `ActivityPane` the secondary one. The pattern is short enough to copy into your own app:

```java {class="cn1-no-try"}
Form mail = new Form("Mail", new FoldLayout(FoldLayout.FALLBACK_PRIMARY_ONLY));
mail.add(FoldLayout.PRIMARY, inbox);
mail.add(FoldLayout.SECONDARY, message);
mail.show();
```

One method, `FeedForm.openBeside`, decides where a post opens. Notices, the feed and the activity list all go through it, so a tap opens the conversation beside the feed on a wide screen and on top of it on a narrow one.

### Built to be read a lot

The server's design goal is that its work grows with how often things change, not how often they're read. A feed is read far more than it's written, so almost every read is a response a CDN can keep:

{{< mermaid >}}
flowchart LR
    A[App] -->|page of ids| CDN
    A -->|post bodies by id| CDN
    A -->|counts| CDN
    A -->|home feed, viewer state| S
    CDN -->|miss| S[Plaza server]
    S --> DB[(Database)]
{{< /mermaid >}}

A feed page carries only post ids and a cursor. Once a cursor is older than a minute nothing can join that page, so the CDN keeps it for a year. Bodies are a separate resource kept for minutes, counts are a third with a short lifetime, so a like never invalidates a post. One interceptor, `FeedCaching`, sets the policy by path:

```java {class="cn1-no-try"}
public static final String NEVER_CHANGES = "public, max-age=3600, s-maxage=31536000";
public static final String HEAD = "public, max-age=5, s-maxage=5, stale-while-revalidate=30";
public static final String RANKED = "public, max-age=30, s-maxage=30, stale-while-revalidate=60";
public static final String BODIES = "public, max-age=60, s-maxage=300, stale-while-revalidate=60";
public static final String COUNTS = "public, max-age=10, s-maxage=10, stale-while-revalidate=20";
public static final String SETTINGS = "public, max-age=30, s-maxage=30, stale-while-revalidate=300";
public static final String MINE = "private, no-store";
public static final String PERSONAL = "private, max-age=10";
```

Home feeds fan out on write into a per-reader inbox, except for accounts above the network's `celebrityThreshold`, whose posts merge in at read time. Reactions are batched in memory and written every two seconds, and every list pages by cursor rather than `OFFSET`, so the hundredth page costs what the first does. Point the server at Cloudflare and a takedown purges exactly the responses that held the post:

```properties
plaza.cdn.cloudflare.zone=<zone id>
plaza.cdn.cloudflare.token=<API token with cache purge permission>
plaza.media.dir=/var/lib/plaza/media
```

Two things the properties don't do. Cloudflare ignores `Vary: Authorization`, so add a cache rule that bypasses the cache for any request carrying an `Authorization` header or the session cookie, and check it before you turn caching on. And the purge is best effort: a failed purge is logged, not reported to the moderator, and the media blob still answers at its own URL until you delete it, so a takedown that must make a picture unreachable deletes the blob too.

To try it, start the server and the simulator from the generated project:

```bash
CN1_PROFILE=dev backend/server.sh run
mvn verify -Psimulator -DskipTests -Dcodename1.platform=javase
```

Sign in as `admin@plaza.example` and open the network designer. The [Plaza user's guide](/developer-guide/#plaza-users-guide) walks through the app, and the [implementor's guide](/developer-guide/#plaza-implementors-guide) covers the server in depth.

## Where it runs

Mail and the socket providers run on iOS, Android, the desktop ports and the simulator, over the new `Socket.connectSecure` TLS sockets. Browsers don't allow raw sockets, so in the JavaScript port reach mail through an HTTP service, and the same goes for a watch app, since Apple keeps raw sockets on watchOS for audio streaming and VoIP apps. A provider built on HTTP or WebSockets works everywhere.

The developer guide's [Messaging chapter](/developer-guide/#messaging-section) has the full reference, including POP3 and polling intervals. Tomorrow: {{< post-link path="/blog/settings-screen-from-one-class" text="your settings screen from one annotated class" >}}.
