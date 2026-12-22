# Third-party packages in a new project

`count-deps.sh <ecosystem> <package>` creates an empty project, adds the one
framework package and counts what the ecosystem's own resolver installs beside
it (normal dependencies only, no dev or build dependencies). Run 2026-12-16.

| Framework | Ecosystem | Version | Third-party packages |
|---|---|---|---|
| Codename One backend | Maven | 8.0-SNAPSHOT | 0 (`maven/backend/pom.xml`: SQLite JDBC optional, the rest test scope) |
| Actix Web | cargo | 4.23.1 | 138 |
