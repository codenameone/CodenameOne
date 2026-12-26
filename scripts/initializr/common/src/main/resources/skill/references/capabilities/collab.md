# com.codename1.collab

Public API in `com.codename1.collab` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CollabAdapter |  | com.codename1.collab.CollabAdapter | A CollabListener whose callbacks do nothing, to extend. | 
CollabDocument |  | com.codename1.collab.CollabDocument | A set of named shared objects that several replicas edit at the same time and that converge without a server deciding anything. | 
CollabListener |  | com.codename1.collab.CollabListener | Hears what happens to a CollabDocument. | 
com.codename1.collab |  | com.codename1.collab | Collaborative editing: data that several people change at once, online or offline, and that ends up the same for everyone. | 
Op |  | com.codename1.collab.Op | One change to a shared object, in the form every replica exchanges. | 
OpCodec |  | com.codename1.collab.OpCodec | Writes operations and version vectors as text, and reads them back. | 
OpId |  | com.codename1.collab.OpId | The identity of one operation: the replica that made it and that replica's Lamport counter when it did. | 
SharedList |  | com.codename1.collab.SharedList | An ordered list of string values that several replicas edit at once: the slides of a deck, the rows of a sheet, the layers of a drawing. | 
SharedMap |  | com.codename1.collab.SharedMap | String keys to string values, concurrently edited: the last write wins. | 
SharedObject |  | com.codename1.collab.SharedObject | A named value inside a CollabDocument that every replica edits concurrently. | 
SharedSequence |  | com.codename1.collab.SharedSequence | The ordered, concurrently editable sequence shared by SharedText and SharedList. | 
SharedText |  | com.codename1.collab.SharedText | Plain text that several people type into at once. | 
