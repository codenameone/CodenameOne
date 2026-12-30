# Working Offline: Syncing Entities

Read this when an app has to keep working without a network and its data lives
on a Codename One backend: field service, delivery, inspections, sales visits.

Do **not** write your own write queue, "dirty" flag, `updated_at` polling or
last-write-wins merge. `@Synced` does all of it, in the transaction that makes
the edit.

| Need | Use |
|---|---|
| Rows edited offline, shared with a server and other users | `@Synced` + `EntitySync` (this file) |
| One user's settings on their own devices | `com.codename1.continuity.sync.SyncedStore` |
| A calendar account | `com.codename1.calendar` sync |

## 1. The entity, in the module both sides share

```java
@Entity
@Synced(counters = "visits")            // counters add up instead of competing
public class WorkOrder {
    @Id(autoIncrement = false)          // the app assigns it: Util.getUUID()
    public String id;
    public String technician;
    public String status;
    public String notes;
    public int visits;
    @SyncedFile @Column(type = "VARCHAR(80)")    // a reference; the bytes travel apart
    public String photo;
}
```

## 2. The app: one database per user

```java
// A hash, because the id becomes a file name (com.codename1.security.Hash)
String name = "work-" + Hash.toHex(Hash.sha256(userId.getBytes("UTF-8")));
EntityManager entities = EntityManager.open(name);
Session session = entities.openSession();
try {
    session.createTables();
} finally {
    session.close();
}
// Who is asking: the server answers 401 without it. The id below only names the database's owner.
NetworkManager.getInstance().setAuthorizer(serverUrl, authorizer);   // e.g. an OidcRequestAuthorizer
EntitySync sync = EntitySync.open(entities, serverUrl + "/sync", userId);
sync.addListener(listener);             // rowsChanged: read the screen again
sync.start();
```

Screens read and write the local database through `Session` and never call the
server. Write in a transaction (`beginTransaction` ... `commitTransaction`).
Everything is on the EDT.

- `sync.getPendingCount()`: edits the server doesn't have. Warn before sign-out.
- `sync.getRefused()`: edits the server turned down, with the reason. Offer
  `retry` and `discard`. Later edits to that row wait until one is chosen.
- `sync.getConflicts()`: both sides changed one field. The server's value
  stands unless the rules say otherwise; offer `keepDevice` and `dismiss`.
- `sync.getErrorCode()`: with `getError()` not null, 0 means no connection and
  -1 a failure on the device itself. Only the first is "offline".
- `sync.syncNow()`: call it when a push or a WebSocket says something changed.
- `sync.files()`: `add(bytes)` answers the reference to store, `read(reference)`
  the content or null, `setDownloadAll(true)` brings all files in advance.
  `files().getRefused()` lists what the server turned down: offer `files().retry`
  and `files().discard`.

Always give the user a screen for refused edits and conflicts. Without one, an
edit that the server refused blocks its row and nobody knows why.

## 3. The server: who sees and changes what

One `@Component` extends `com.codename1.backend.sync.SyncRules`. The build fails
without it.

```java
@Component
public class WorkOrderSync extends SyncRules {
    @Override
    public Collection<String> scopesFor(String user, Session session) {
        return Collections.singletonList("tech/" + user);
    }

    @Override
    public Collection<String> scopesOf(Object row, Session session) {
        String technician = ((WorkOrder) row).technician;
        return technician == null ? Collections.<String>emptyList()
                : Collections.singletonList("tech/" + technician);
    }

    @Override
    public String refuse(SyncWrite write, Session session) {
        if (!write.changesOnly("status", "notes", "visits", "photo")) {
            return "Only the office can change that";
        }
        return write.isInUserScope() ? null : "This order is no longer yours";
    }
}
```

`refuse` is the access check for every device write: treat what arrives as
untrusted. The default lets everyone who can read a row change and delete it, so a
scope that many users read needs a `refuse`. Put rules that the app also applies in the shared module and call
them from both. Protect `cn1.sync.path` (default
`/sync`) and everything under it like any other path: files travel at
`/sync/file`, so a rule for `/sync` alone stops the photos.

The server's own writes through a session or a repository are sent to the
devices with no extra code. A plain `Dao` and native SQL updates of a synced
entity are refused; one of another table may read it in a subquery. SQL
databases only.

- `dependentsOf(row, session)` in the rules: the rows whose scope follows this
  one's, such as the checklist of an order. Without it they stay with the old
  technician when the order moves.
- `changed(scopes)` in the rules: send the push or WebSocket message from here
  that makes the devices call `syncNow()`.
- `deviceWins(...)` in the rules, or `@Synced(conflict = SyncConflict.CLIENT_WINS)`
  on the entity: the device's value stands when both sides changed one field.
- `SyncServer.touchAll(entities, WorkOrder.class)`: after a release that changes
  `scopesOf`, or after raw SQL or another program changed synced rows.
- `SyncServer.forgetUser(entities, user)`: when an account is deleted.
- `fileArrived(user, reference, rows)` in the rules: a file came, for these rows.
- An edit can only refer to a synced row that its user reads.

On the device, raw SQL on `EntityManager.database()` is not recorded and never
reaches the server: write synced rows through a `Session`.

## 4. Prove it

Stop the server, restart the app, do the work, start the server, and compare the
rows on both sides. A test that only mocks a failing request misses what
matters: the restart, and the first screen without a network. The Fieldline
sample's `OfflineDayTest` does this. Its `SyncTroubleTest` covers a refused edit
and a conflict.
