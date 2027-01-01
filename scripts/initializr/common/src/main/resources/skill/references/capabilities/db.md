# com.codename1.db

Public API in `com.codename1.db` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.db |  | com.codename1.db | SQLite database access, with optional encryption at rest. | 
com.codename1.db.sql |  | com.codename1.db.sql | Database servers over their own wire protocols, with no JDBC driver: Postgres, MySql, SqlServer and Oracle, each a ServerSession. | 
Cursor |  | com.codename1.db.Cursor | Iterates over the results returned from a database query. | 
CursorExt |  | com.codename1.db.CursorExt | Optional cursor capabilities, in the same spirit as RowExt. | 
Database | SQLite, SQL database, Room (raw), sqflite, Core Data (raw), local database, JDBC | com.codename1.db.Database | Allows access to SQLite specifically connecting to a database and executing sql queries on the data. | 
DatabaseConfig |  | com.codename1.db.DatabaseConfig | Describes how a database should be opened, and in particular how it is keyed. | 
DatabaseEncryptionException |  | com.codename1.db.DatabaseEncryptionException | Thrown when an encrypted database cannot be opened, keyed or converted. | 
Dialect |  | com.codename1.db.sql.Dialect | What the three engines spell differently, in one place. | 
Engines |  | com.codename1.db.sql.Engines | The server engines a database URL can name: their schemes, canonical names and default ports. | 
Migrations |  | com.codename1.db.Migrations | Versioned schema migrations for the application's SQLite database. | 
MySql |  | com.codename1.db.sql.MySql | A MySQL client speaking the client/server protocol directly, for the same reason as Postgres: a translated server binary has no JDBC. | 
MySqlDatabase |  | com.codename1.db.MySqlDatabase | A MySQL or MariaDB server, over its wire protocol with no driver. | 
Oracle |  | com.codename1.db.sql.Oracle | An Oracle Database client speaking TNS and TTC, the protocol of Oracle's own "thin" drivers. | 
OracleDatabase |  | com.codename1.db.OracleDatabase | A Oracle Database server, over its wire protocol with no driver. | 
Postgres |  | com.codename1.db.sql.Postgres | A PostgreSQL client speaking the v3 frontend/backend protocol directly. | 
PostgresDatabase |  | com.codename1.db.PostgresDatabase | A PostgreSQL server, over its wire protocol with no driver. | 
QueryRows |  | com.codename1.db.sql.QueryRows | Driver result rows with their physical projection width, before duplicate labels are collapsed into the row maps. | 
Row |  | com.codename1.db.Row | The Row interface is returned by com.codename1.db.Cursor#getRow() to provide access to the content of an individual row. | 
RowExt |  | com.codename1.db.RowExt | An extension of the Row interface to support #wasNull(). | 
RowMapper |  | com.codename1.db.RowMapper | Makes an object of a row, for Database#query(java.lang.String, com.codename1.db.RowMapper, java.lang.Object...). | 
ServerDatabase |  | com.codename1.db.ServerDatabase | A Database on a database server rather than a local SQLite file: the base of PostgresDatabase, MySqlDatabase, SqlServerDatabase and OracleDatabase. | 
ServerSession |  | com.codename1.db.sql.ServerSession | An open session with a database server: Postgres, MySql, SqlServer or Oracle. | 
SqlFailure |  | com.codename1.db.sql.SqlFailure | A database error that a caller can act on: a transaction that lost a race with another one (#CONCURRENCY) or a write a constraint refused (#INTEGRITY). | 
SqlPlatform |  | com.codename1.db.sql.SqlPlatform | What the wire clients need from the target they run on: a socket, random bytes, and the exceptions a caller catches. | 
SqlServer |  | com.codename1.db.sql.SqlServer | A SQL Server client speaking TDS 7.4, the Tabular Data Stream, written from Microsoft's published MS-TDS specification. | 
SqlServerDatabase |  | com.codename1.db.SqlServerDatabase | A SQL Server server, over its wire protocol with no driver. | 
SqlSocket |  | com.codename1.db.sql.SqlSocket | A connection to a database server, as the wire clients in this package see it. | 
ThreadSafeDatabase |  | com.codename1.db.ThreadSafeDatabase | Confines a database and its cursors to a single thread. | 
TransactionIsolation |  | com.codename1.db.sql.TransactionIsolation | The transaction isolation a caller asks a wire client for. | 
