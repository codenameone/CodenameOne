# com.codename1.orm

Public API in `com.codename1.orm` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AttributeConverter |  | com.codename1.orm.session.AttributeConverter | Reflection-free conversion between a domain value and one SQL scalar. | 
com.codename1.orm |  | com.codename1.orm | Runtime entry points for the build-time SQLite ORM. | 
com.codename1.orm.repository |  | com.codename1.orm.repository | Build-time repository interfaces over managed ORM sessions. | 
com.codename1.orm.session |  | com.codename1.orm.session | Managed persistence contexts and queries for the client and backend ORMs. | 
com.codename1.orm.sync |  | com.codename1.orm.sync | Working offline with the server's own entities. | 
CrudRepository | Spring Data repository, CrudRepository, DAO, repository pattern | com.codename1.orm.repository.CrudRepository | Base contract for generated repositories. | 
Dao |  | com.codename1.orm.Dao | Runtime contract a build-time-generated @Entity data access object implements. | 
EditConflict | merge conflict, sync conflict, concurrent edit | com.codename1.orm.sync.EditConflict | An edit of this device that met another change to the same thing. | references/offline-sync.md
EditedRow |  | com.codename1.orm.sync.EditedRow | What one transaction did to one row. | 
EntityManager | ORM, JPA, Hibernate, Room, Core Data, entity persistence, EntityManager | com.codename1.orm.EntityManager | Public entry point for the build-time SQLite ORM. | 
EntitySync | offline first, offline sync, data sync, sync engine, replication, delta sync, write queue, outbox, mutation queue, WatermelonDB, PowerSync, Realm Sync, Couchbase Lite, Firestore offline, NSPersistentCloudKitContainer, Room sync adapter, SyncAdapter, sync local database with server | com.codename1.orm.sync.EntitySync | Keeps the @Synced entities of a device's database and a server in step. | references/offline-sync.md
EntitySyncListener |  | com.codename1.orm.sync.EntitySyncListener | Told what EntitySync does. | 
Identifier |  | com.codename1.orm.session.Identifier | Immutable composite identity, in the model's declared identifier-field order. | 
JpqlQuery |  | com.codename1.orm.session.JpqlQuery | A mutable query obtained from Session#createQuery(String, Class) or Session#createNativeQuery(String, Class). | 
LazyInitializationException |  | com.codename1.orm.session.LazyInitializationException | An unloaded association was accessed after its session was detached or closed. | 
Lock |  | com.codename1.orm.repository.Lock | Applies a lock to a findById lookup in the caller-owned transaction. | 
LockMode |  | com.codename1.orm.session.LockMode | Explicit row-lock modes. | 
Modifying |  | com.codename1.orm.repository.Modifying | Marks a repository @Query method whose statement is a bulk UPDATE or DELETE. | 
OptimisticLockException |  | com.codename1.orm.session.OptimisticLockException | The row was changed or removed since it was loaded. | 
PageRequest |  | com.codename1.orm.repository.PageRequest | An immutable offset and positive maximum row count. | 
Param |  | com.codename1.orm.repository.Param | Names a declared query parameter without its colon. | 
PersistenceException |  | com.codename1.orm.session.PersistenceException | An ORM failure, including an underlying database failure during lazy access. | 
Query |  | com.codename1.orm.repository.Query | Declares JPQL, or scalar native SQL when nativeSql is true. | 
Query |  | com.codename1.orm.session.Query | A mutable, parameterized query obtained from Session#query(Class). | 
Ref |  | com.codename1.orm.Ref | A to-one relationship of a record entity, read on first use. | 
RefusedEdit | rejected edit, rejected mutation, failed upload, sync error queue | com.codename1.orm.sync.RefusedEdit | A transaction of this device the server did not accept. | references/offline-sync.md
Repositories |  | com.codename1.orm.repository.Repositories | Creates session-bound repositories through factories installed by the generated DAO bootstrap. | 
Repository |  | com.codename1.orm.repository.Repository | Generates an implementation named InterfaceNameCn1Repository at build time. | 
SchemaReport |  | com.codename1.orm.session.SchemaReport | What Session#schemaReport() found when it compared the registered mappings with the tables that already exist. | 
Session |  | com.codename1.orm.session.Session | A persistence context obtained from an entity manager's openSession() method. | 
SyncFiles | offline photo upload, resumable upload, attachment sync, background file upload queue | com.codename1.orm.sync.SyncFiles | The files of the rows a device syncs: photos, signatures, recordings. | references/offline-sync.md
