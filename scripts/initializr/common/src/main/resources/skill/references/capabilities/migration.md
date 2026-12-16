# com.codename1.migration

Public API in `com.codename1.migration` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.migration |  | com.codename1.migration | Versioned database migrations, shared by applications and the Codename One backend. | 
JavaMigration |  | com.codename1.migration.JavaMigration | A migration written in Java, for a change SQL cannot express: recomputing a column, moving data between tables with logic in between. | 
MigrateResult |  | com.codename1.migration.MigrateResult | What one Migrator#migrate() call did. | 
MigrationCallback |  | com.codename1.migration.MigrationCallback | Code run at a point of a migration run, as Flyway's Callback is: before and after migrate, each migration, validate, undo and the other commands. | 
MigrationContext |  | com.codename1.migration.MigrationContext | What a JavaMigration may do to the database it is migrating. | 
MigrationException |  | com.codename1.migration.MigrationException | A migration run that was refused or failed. | 
MigrationInfo |  | com.codename1.migration.MigrationInfo | One row of Migrator#info(): a migration this build carries, one the database recorded, or both. | 
MigrationSet |  | com.codename1.migration.MigrationSet | A named group of migrations with its own history table. | 
MigrationState |  | com.codename1.migration.MigrationState | Where one migration stands, as reported by Migrator#info(). | 
Migrator | database migration, Flyway, Liquibase, schema migration | com.codename1.migration.Migrator | Runs one MigrationSet against one database. | 
