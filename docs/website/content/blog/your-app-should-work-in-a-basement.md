---
title: "Your App Should Work in a Basement"
slug: your-app-should-work-in-a-basement
url: /blog/your-app-should-work-in-a-basement/
date: '2027-01-03'
author: Shai Almog
description: "Three separate features that work without a signal: database rows that sync themselves with one annotation, documents that merge when several people edit them, and full text search that runs on the device. With code in Java and Python."
feed_html: "<img src=\"https://www.codenameone.com/blog/your-app-should-work-in-a-basement.jpg\" alt=\"Your app should work in a basement\" /> Three features that work without a signal: rows that sync themselves, documents several people edit at once, and full text search on the device."
series: ["release-2027-01-01"]
---

![Your app should work in a basement](/blog/your-app-should-work-in-a-basement.jpg)

Boilers live in basements. So do electrical panels, server rooms and half the parking garages in the world. The people who fix them carry a phone with your app on it, and your app says "No connection. Try again."

They don't try again. They write it on paper, type it in at home, and hate your app.

Codename One now has three features for this. They solve different problems, and you can use any of them without the others:

| You have | Use | From |
|---|---|---|
| Rows from your server, with rules about who sees them | [`@Synced` and `EntitySync`](#rows-that-sync-themselves) | Java |
| A document that several people edit at once | [`CollabDocument`](#two-people-one-paragraph-no-signal) | Java, Python |
| Notes, messages or manuals that people need to search | [`SearchIndex`](#find-it-again-on-the-plane) | Java, Python |

A field service app needs the first. A shared notebook needs the second. Anything with more than a screenful of text needs the third.

## Rows that sync themselves

Everybody knows offline is the right answer, and almost everybody postpones it, because the real thing is a monster. You need a local copy, a queue of edits, retries that don't send things twice, rules for who may see what, and a plan for when the office changed the same job. We built that monster so you can add it with an annotation:

```java {class="cn1-no-try"}
@Entity
@Synced(counters = "visits")
public class WorkOrder {
    @Id(autoIncrement = false)
    public String id;          // a UUID, so a phone can create rows offline
    public String technician;
    public String title;
    public String status;
    public String notes;
    public int visits;         // two phones that each add one make two
    @SyncedFile
    @Column(type = "VARCHAR(80)")
    public String photo;       // travels beside the row, and resumes
}
```

Put the class in the module your app and server share. It's the entity on both sides.

Your screens talk to the local database and never wait for the server:

```java {class="cn1-no-try"}
Session session = entities.openSession();
try {
    session.beginTransaction();
    WorkOrder order = session.find(WorkOrder.class, id);
    if (order != null) {   // the office may have given it to somebody else
        order.status = "DONE";
        order.notes = "Replaced the pump seal";
    }
    session.commitTransaction();
} finally {
    session.close();
}
```

That's regular ORM code. There's no "if offline" in it, and there won't be one anywhere else either. The edit and its place in the queue are saved in the same transaction, so if the phone dies a second later you have both.

{{< mermaid >}}
flowchart LR
    A[Screen] -->|reads and writes| B[(Database on the phone)]
    B -->|queued edits, when there's a signal| C[Sync]
    C -->|what this user may see| B
    C <--> D[Your rules on the server]
    D <--> E[(Server database)]
    F[The office] --> E
{{< /mermaid >}}

Turning it on is short too:

```java {class="cn1-no-try"}
EntitySync sync = EntitySync.open(entities, server + "/sync", user);
sync.addListener(new EntitySyncListener() {
    @Override
    public void rowsChanged(List<Class<?>> changed) {
        refresh.run();   // something arrived: read the screen's rows again
    }

    @Override
    public void statusChanged(EntitySync source) {
        refresh.run();   // a photo may have arrived after its row
    }
});
sync.files().setDownloadAll(true);   // photos too, before the signal is gone
sync.start();
```

Photos don't hold up the line. The row goes first and the file follows in parts, continuing where it stopped when the connection drops.

### The server has the last word

A phone in somebody's pocket shouldn't decide what it gets to read. One class on your server does:

```java {class="cn1-no-try"}
@Component
public class WorkOrderSync extends SyncRules {
    /** What this user's devices hold. */
    @Override
    public Collection<String> scopesFor(String user, Session session) {
        return Collections.singletonList("tech/" + user);
    }

    /** Where a row belongs, so who receives it. */
    @Override
    public Collection<String> scopesOf(Object row, Session session) {
        String technician = ((WorkOrder) row).technician;
        return technician == null ? Collections.<String>emptyList()
                : Collections.singletonList("tech/" + technician);
    }

    /** Why a device's edit isn't stored, or null to store it. */
    @Override
    public String refuse(SyncWrite write, Session session) {
        boolean work = write.changesOnly("status", "notes", "visits", "photo");
        if (write.isInUserScope() && (work || write.isInsert())) {
            return null;
        }
        return work && !write.isInsert() ? "This order is no longer yours"
                : "Only the office can change that";
    }
}
```

Reassign an order and it leaves Dana's phone and shows up on Marcus's. You didn't write code for that. It follows from the scope.

### When both sides changed it

Edits merge field by field. The office moves the appointment while the technician writes a note, and both changes stand.

When both touched the same field, somebody has to win. By default it's the server, and the value from the phone goes on a list of conflicts so the user can bring it back. You can turn that around for an entity, or for a single field. An edit your server refuses stays on the phone with your explanation, where the user can correct it or drop it.

Most sync bugs I've seen were quiet. Something vanished and nobody could say when. Here an edit is stored, or it's on a list where the user can see it.

### A whole day without a signal

**Fieldline** is our field service sample, and it now works this way from the first job to the last. The route, checklists, photos, customer signature and time clock all live on the phone. A Sync screen shows what's waiting, what was refused and what's in conflict.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,180px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-0101/fieldline-today.png" alt="A technician's day in Fieldline with a map and the next job" loading="lazy" style="width:100%;height:auto" /><figcaption>The day, on the phone.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-0101/fieldline-job.png" alt="A job in Fieldline with the customer, the address and its status" loading="lazy" style="width:100%;height:auto" /><figcaption>The job, two floors down.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-0101/fieldline-checklist.png" alt="A checklist in Fieldline with pass, fail and not applicable for each item" loading="lazy" style="width:100%;height:auto" /><figcaption>The checklist, filled in by the boiler.</figcaption></figure>
</div>
{{< /guide-block >}}

Our test for it stops the server, restarts the app, and works through the day. You can start from the complete project in the [Initializr](/initializr/).

## Two people, one paragraph, no signal

This one has nothing to do with databases. Two people fix the same paragraph, one of them on a train, and "last save wins" throws away somebody's work.

`com.codename1.collab` gives you text, lists and maps that merge. Every device applies its own edits at once and takes in the others whenever they arrive, in any order. The technique is called a CRDT, and you can use it without knowing that:

{{< code-langs >}}
```java
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;

CollabDocument ann = new CollabDocument("ann-phone");
CollabDocument ben = new CollabDocument("ben-laptop");

ann.getText("notes").insert(0, "Meet at the station.");
ben.receiveAll(ann.getLog());

// Both lose the network, and both keep typing.
ann.getText("notes").insert(0, "URGENT: ");
ben.getText("notes").replace(12, 7, "harbor");

// The network is back. Each sends what the other is missing.
List<Op> forBen = ann.opsSince(ben.getVersion());
List<Op> forAnn = ben.opsSince(ann.getVersion());
ben.receiveAll(forBen);
ann.receiveAll(forAnn);
System.out.println(ann.getText("notes") + " / " + ben.getText("notes"));
ann.undo();
System.out.println(ann.getText("notes"));
new Label(ann.getText("notes").toString())
```
```python
from java.com.codename1.collab import CollabDocument

ann = CollabDocument("ann-phone")
ben = CollabDocument("ben-laptop")

ann.getText("notes").insert(0, "Meet at the station.")
ben.receiveAll(ann.getLog())

# Both lose the network, and both keep typing.
ann.getText("notes").insert(0, "URGENT: ")
ben.getText("notes").replace(12, 7, "harbor")

# The network is back. Each sends what the other is missing.
for_ben = ann.opsSince(ben.getVersion())
for_ann = ben.opsSince(ann.getVersion())
ben.receiveAll(for_ben)
ann.receiveAll(for_ann)

print(ann.getText("notes").toString())
print(ben.getText("notes").toString())
ann.undo()
print(ann.getText("notes").toString())
```
{{< /code-langs >}}

It prints `URGENT: Meet at the harbor.` on both devices. Then Ann presses undo, her "URGENT" goes away, and Ben's harbor stays. Undo takes back your own work and leaves everybody else's.

{{< guide-block >}}
<div class="release-screenshots" style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,200px),1fr));gap:16px;align-items:start;margin:24px 0">
<figure style="margin:0"><img src="/blog/media-0101/collab-before.png" alt="Two copies of one note that say Meet at the station" loading="lazy" style="width:100%;height:auto" /><figcaption>Same note on both.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-0101/collab-offline.png" alt="Ann added URGENT to her copy while Ben changed station to harbor in his" loading="lazy" style="width:100%;height:auto" /><figcaption>Two edits, no network.</figcaption></figure>
<figure style="margin:0"><img src="/blog/media-0101/collab-merged.png" alt="Both copies now say URGENT: Meet at the harbor" loading="lazy" style="width:100%;height:auto" /><figcaption>Merged on both.</figcaption></figure>
</div>
{{< /guide-block >}}

**[Press the buttons yourself](/playground/?lang=python&code=ZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEuY29sbGFiIGltcG9ydCBDb2xsYWJEb2N1bWVudApmcm9tIGphdmEuY29tLmNvZGVuYW1lMS51aSBpbXBvcnQgQnV0dG9uLCBGb3JtLCBMYWJlbCwgVGV4dEFyZWEKZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEudWkubGF5b3V0cyBpbXBvcnQgQm94TGF5b3V0Cgphbm4gPSBDb2xsYWJEb2N1bWVudCgiYW5uLXBob25lIikKYmVuID0gQ29sbGFiRG9jdW1lbnQoImJlbi1sYXB0b3AiKQphbm4uZ2V0VGV4dCgibm90ZXMiKS5pbnNlcnQoMCwgIk1lZXQgYXQgdGhlIHN0YXRpb24uIikKYmVuLnJlY2VpdmVBbGwoYW5uLmdldExvZygpKQoKZm9ybSA9IEZvcm0oIlNoYXJlZCBub3RlIiwgQm94TGF5b3V0LnkoKSkKYW5uX3ZpZXcgPSBUZXh0QXJlYSgiIiwgMiwgNDApCmJlbl92aWV3ID0gVGV4dEFyZWEoIiIsIDIsIDQwKQoKCmRlZiByZWZyZXNoKCk6CiAgICBhbm5fdmlldy5zZXRUZXh0KGFubi5nZXRUZXh0KCJub3RlcyIpLnRvU3RyaW5nKCkpCiAgICBiZW5fdmlldy5zZXRUZXh0KGJlbi5nZXRUZXh0KCJub3RlcyIpLnRvU3RyaW5nKCkpCiAgICBmb3JtLnJldmFsaWRhdGUoKQoKCmRlZiBlZGl0KGV2ZW50KTogICAgIyBib3RoIGFyZSBvZmZsaW5lCiAgICBhbm4uZ2V0VGV4dCgibm90ZXMiKS5pbnNlcnQoMCwgIlVSR0VOVDogIikKICAgIGJlbi5nZXRUZXh0KCJub3RlcyIpLnJlcGxhY2UoMTIsIDcsICJoYXJib3IiKQogICAgcmVmcmVzaCgpCgoKZGVmIHN5bmMoZXZlbnQpOiAgICAjIHRoZSBuZXR3b3JrIGlzIGJhY2sKICAgIGZvcl9iZW4gPSBhbm4ub3BzU2luY2UoYmVuLmdldFZlcnNpb24oKSkKICAgIGZvcl9hbm4gPSBiZW4ub3BzU2luY2UoYW5uLmdldFZlcnNpb24oKSkKICAgIGJlbi5yZWNlaXZlQWxsKGZvcl9iZW4pCiAgICBhbm4ucmVjZWl2ZUFsbChmb3JfYW5uKQogICAgcmVmcmVzaCgpCgoKZGVmIHVuZG8oZXZlbnQpOiAgICAjIHRha2VzIGJhY2sgQW5uJ3MgbGFzdCBlZGl0LCBhbmQgb25seSBoZXJzCiAgICBpZiBhbm4uY2FuVW5kbygpOgogICAgICAgIGFubi51bmRvKCkKICAgIHJlZnJlc2goKQoKCmZvcm0uYWRkQWxsKExhYmVsKCJBbm4ncyBwaG9uZSIpLCBhbm5fdmlldywgTGFiZWwoIkJlbidzIGxhcHRvcCIpLCBiZW5fdmlldykKZm9yIG5hbWUsIGFjdGlvbiBpbiAoKCJCb3RoIGVkaXQgb2ZmbGluZSIsIGVkaXQpLCAoIlN5bmMiLCBzeW5jKSwKICAgICAgICAgICAgICAgICAgICAgKCJBbm4gcHJlc3NlcyBVbmRvIiwgdW5kbykpOgogICAgYnV0dG9uID0gQnV0dG9uKG5hbWUpCiAgICBidXR0b24uc2V0VUlJRCgiUmFpc2VkQnV0dG9uIikKICAgIGJ1dHRvbi5hZGRBY3Rpb25MaXN0ZW5lcihhY3Rpb24pCiAgICBmb3JtLmFkZChidXR0b24pCnJlZnJlc2goKQpmb3JtLnNob3coKQo)**. It's the real API, running in your browser in Python.

Your server only has to pass messages along, and each one is a line of text. Check who may write to a document before you forward an edit, because the document itself accepts any.

## Find it again, on the plane

Your user remembers two words from a note they wrote in May. They're on a plane, and your search box calls a server. `SearchIndex` is a full text index on the device. It ranks results, understands phrases, and matches while the user is still typing:

{{< code-langs >}}
```java
import com.codename1.search.*;

SearchIndex index = new SearchIndex();
index.put(new SearchDocument("trip-7", "Lisbon in May")
        .add(SearchDocument.FIELD_HEADING, "h1", "Where to stay")
        .add(SearchDocument.FIELD_BODY, "p1", "The guest house near the river has two rooms"));

Container results = new Container(BoxLayout.y());
for (SearchHit hit : index.search("\"guest house\" riv", 20)) {
    results.add(new SpanLabel(hit.getTitle() + ": " + hit.getMarkedSnippet("[", "]")));
}
results
```
```python
from java.com.codename1.components import SpanLabel
from java.com.codename1.search import SearchDocument, SearchIndex
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BoxLayout

index = SearchIndex()
index.put(SearchDocument("trip-7", "Lisbon in May")
          .add(SearchDocument.FIELD_HEADING, "h1", "Where to stay")
          .add(SearchDocument.FIELD_BODY, "p1", "The guest house near the river has two rooms"))

results = Container(BoxLayout.y())
for hit in index.search('"guest house" riv', 20):
    results.add(SpanLabel(f"{hit.getTitle()}: {hit.getMarkedSnippet('[', ']')}"))
```
{{< /code-langs >}}

That finds `The [guest] [house] near the [river] has two rooms`. The query never leaves the phone, and the index is encrypted when you save it.

{{< guide-block >}}
<figure style="margin:24px auto;max-width:420px"><img src="/blog/media-0101/search-notes.png" alt="Typing guest riv in a notes app finds two notes and marks the matching words" loading="lazy" style="width:100%;height:auto" /><figcaption>The results follow the typing.</figcaption></figure>
{{< /guide-block >}}

**[Type in the search box yourself](/playground/?lang=python&code=ZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEuY29tcG9uZW50cyBpbXBvcnQgU3BhbkxhYmVsCmZyb20gamF2YS5jb20uY29kZW5hbWUxLnNlYXJjaCBpbXBvcnQgU2VhcmNoRG9jdW1lbnQsIFNlYXJjaEluZGV4CmZyb20gamF2YS5jb20uY29kZW5hbWUxLnVpIGltcG9ydCBDb250YWluZXIsIEZvcm0sIExhYmVsLCBUZXh0RmllbGQKZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEudWkubGF5b3V0cyBpbXBvcnQgQm94TGF5b3V0CgpOT1RFUyA9IHsKICAgICJMaXNib24gaW4gTWF5IjogIlRoZSBndWVzdCBob3VzZSBuZWFyIHRoZSByaXZlciBoYXMgdHdvIHJvb21zLiIsCiAgICAiQm9pbGVyLCBFbG0gU3RyZWV0IjogIlJlcGxhY2VkIHRoZSBwdW1wIHNlYWwuIENoZWNrIHRoZSBwcmVzc3VyZSBpbiBNYXJjaC4iLAogICAgIkJvb2sgY2x1YiI6ICJBbm5hIGlzIGhvc3RpbmcuIEJyaW5nIHRoZSByaXZlciBib29rIGFuZCBhIGd1ZXN0LiIsCiAgICAiUGFja2luZyBsaXN0IjogIlJhaW4gamFja2V0LCBjaGFyZ2VyLCBhbmQgdGhlIGtleXMgdG8gdGhlIGhvdXNlLiIsCn0KCmluZGV4ID0gU2VhcmNoSW5kZXgoKQpmb3IgdGl0bGUsIHRleHQgaW4gTk9URVMuaXRlbXMoKToKICAgIGluZGV4LnB1dChTZWFyY2hEb2N1bWVudCh0aXRsZSwgdGl0bGUpCiAgICAgICAgICAgICAgLmFkZChTZWFyY2hEb2N1bWVudC5GSUVMRF9CT0RZLCAicDEiLCB0ZXh0KSkKCmZvcm0gPSBGb3JtKCJNeSBub3RlcyIsIEJveExheW91dC55KCkpCnF1ZXJ5ID0gVGV4dEZpZWxkKCJndWVzdCByaXYiLCAiU2VhcmNoIHlvdXIgbm90ZXMiKQpyZXN1bHRzID0gQ29udGFpbmVyKEJveExheW91dC55KCkpCgoKZGVmIHNlYXJjaCgqZXZlbnQpOiAgICAjIHJ1bnMgb24gZXZlcnkga2V5CiAgICByZXN1bHRzLnJlbW92ZUFsbCgpCiAgICBmb3IgaGl0IGluIGluZGV4LnNlYXJjaChxdWVyeS5nZXRUZXh0KCksIDIwKToKICAgICAgICByZXN1bHRzLmFkZChMYWJlbChoaXQuZ2V0VGl0bGUoKSkpCiAgICAgICAgcmVzdWx0cy5hZGQoU3BhbkxhYmVsKGhpdC5nZXRNYXJrZWRTbmlwcGV0KCJbIiwgIl0iKSkpCiAgICBmb3JtLnJldmFsaWRhdGUoKQoKCnF1ZXJ5LmFkZERhdGFDaGFuZ2VkTGlzdGVuZXIoc2VhcmNoKQpmb3JtLmFkZEFsbChxdWVyeSwgcmVzdWx0cykKc2VhcmNoKCkKZm9ybS5zaG93KCkK)**. The whole app is 34 lines of Python.

Give it vectors from an embedding model and it searches by meaning as well, so "place to sleep" finds the guest house.

Shared text, undo, offline, and search. That's most of an app for taking notes. Somebody reading this should build it.

## Use them together

A document can be a row that syncs, with a `CollabDocument` for the text inside it. The sync server needs a Codename One backend with SQLite, PostgreSQL, MySQL, MariaDB, SQL Server or Oracle.

Try it properly: put your app on your phone, switch to airplane mode and go through a whole working day. **[Codename One Instant](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)** gets your code onto an iPhone in seconds, and the beta is open.

The guide has chapters on [offline sync](/developer-guide/offline-sync/), [collaborative editing](/developer-guide/collaboration/) and [on-device search](/developer-guide/on-device-search/).

Tomorrow: {{< post-link path="/blog/let-your-users-script-your-app" text="Let Your Users Script Your App" >}}.
