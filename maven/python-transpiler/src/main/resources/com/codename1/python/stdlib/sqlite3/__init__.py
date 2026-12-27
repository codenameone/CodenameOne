# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# Licensed under the GNU General Public License version 2 with the Classpath
# exception, as the rest of the Codename One Python runtime.
"""The DB-API 2.0 interface to SQLite, over the platform's own engine.

In an application the database is Codename One's `Database`: a bare file
name lands in the application's database directory, `:memory:` is a
private database removed when it is closed. Connections, cursors, `Row`,
qmark, numbered and named parameters, adapters and converters
(`PARSE_COLNAMES`, and `PARSE_DECLTYPES` for columns read straight from
one table), the legacy and the `autocommit` transaction control,
`executescript`, `iterdump` and the exception hierarchy behave as in
CPython.

`create_function` works where the platform's SQLite lets one be
registered (the JVM); elsewhere it raises `NotSupportedError`. Not provided,
raising `NotSupportedError`: aggregates and collations, `backup`,
`blobopen`, loading extensions.
"""

import datetime as _datetime

import _cn1sql

# The two builtins every execute and fetchone calls, read as globals: a
# module's attribute is a lookup by name on each call, a global is a slot.
_fast_execute = _cn1sql.execute
_fast_fetchone = _cn1sql.fetchone
# A cursor's rows still to read let the connection keep its read lock between
# statements, as CPython's pending statement does (PySql.Connection.pending).

apilevel = "2.0"
threadsafety = 1
paramstyle = "qmark"
version = "2.6.0"
version_info = (2, 6, 0)
sqlite_version = "3.45.0"
sqlite_version_info = (3, 45, 0)

PARSE_DECLTYPES = 1
PARSE_COLNAMES = 2
LEGACY_TRANSACTION_CONTROL = -1

SQLITE_OK = 0
SQLITE_DENY = 1
SQLITE_IGNORE = 2


class Warning(Exception):
    pass


class Error(Exception):
    sqlite_errorcode = None
    sqlite_errorname = None


class InterfaceError(Error):
    pass


class DatabaseError(Error):
    pass


class DataError(DatabaseError):
    pass


class OperationalError(DatabaseError):
    pass


class IntegrityError(DatabaseError):
    pass


class InternalError(DatabaseError):
    pass


class ProgrammingError(DatabaseError):
    pass


class NotSupportedError(DatabaseError):
    pass


class PrepareProtocol:
    pass


Binary = memoryview

adapters = {}
# Whether no adapter is registered for a storage type, by the size of `adapters`
# it was worked out for; register_adapter clears it. Asked on every execute, and
# building the five keys each time was most of a short INSERT.
_plain_state = [False, -1]
converters = {}


def register_adapter(type_, adapter):
    adapters[(type_, PrepareProtocol)] = adapter
    _plain_state[1] = -1


def register_converter(name, converter):
    converters[name.upper()] = converter


def adapt(obj, proto=PrepareProtocol, alt=None):
    a = adapters.get((type(obj), proto))
    if a is not None:
        return a(obj)
    conform = getattr(obj, "__conform__", None)
    if conform is not None:
        r = conform(proto)
        if r is not None:
            return r
    if alt is not None:
        return alt
    raise ProgrammingError("can't adapt")


register_adapter(_datetime.date, lambda d: d.isoformat())
register_adapter(_datetime.datetime, lambda d: d.isoformat(" "))


def _convert_date(b):
    return _datetime.date(*map(int, b.split(b"-")))


def _convert_timestamp(b):
    datepart, timepart = b.split(b" ")
    year, month, day = map(int, datepart.split(b"-"))
    timepart_full = timepart.split(b".")
    hours, minutes, seconds = map(int, timepart_full[0].split(b":"))
    microseconds = 0
    if len(timepart_full) == 2:
        microseconds = int("{:0<6.6}".format(timepart_full[1].decode()))
    return _datetime.datetime(year, month, day, hours, minutes, seconds, microseconds)


register_converter("date", _convert_date)
register_converter("timestamp", _convert_timestamp)


# How the backend's Db (vm/backend, the server) wraps SQLite's message:
# "Query failed: no such table: t [SELECT * FROM t]".
_DB_WRAPPERS = ("Statement failed: ", "Query failed: ", "Could not prepare: ")


def _unwrap_statement(rest: str, sql) -> str:
    """SQLite's message out of "<message> [<statement>]". The statement is the
    call's SQL or a part of it (one statement of a script), so the split is the
    first " [" whose remainder sql holds. With no sql, or none that holds it, the
    statement is one the call did not write -- the module's own COMMIT, or the
    BEGIN the runtime opens before the call's INSERT -- and the split is the last."""
    if sql is not None:
        i = rest.find(" [")
        while i >= 0:
            if rest[i + 2:-1] in sql:
                return rest[:i]
            i = rest.find(" [", i + 1)
    i = rest.rfind(" [")
    return rest[:i] if i >= 0 else rest


def _engine_error(e, sql=None):
    """The DB-API exception for an engine failure's message; sql is the
    statement that failed, when it was the caller's."""
    msg = str(e)
    for w in _DB_WRAPPERS:
        if msg.startswith(w) and msg.endswith("]"):
            msg = _unwrap_statement(msg[len(w):], sql)
            break
    # Drivers wrap SQLite's own message: "[SQLITE_ERROR] SQL error or
    # missing database (no such table: t)". The part in the last
    # parentheses is what SQLite said.
    if msg.startswith("[SQLITE_") and msg.endswith(")"):
        depth = 0
        i = len(msg) - 1
        while i >= 0:
            c = msg[i]
            if c == ")":
                depth += 1
            elif c == "(":
                depth -= 1
                if depth == 0:
                    break
            i -= 1
        if i > 0:
            msg = msg[i + 1:-1]
    elif msg.startswith("Failed to "):
        # The native ports (iOS, Linux, Windows) write "<what failed>:
        # <SQLite's message>"; the context ends at the first ": ".
        sep = msg.find(": ")
        if sep > 0:
            msg = msg[sep + 2:]
    elif msg.startswith("SQL error: "):
        # What the native ports' script runner (sqlDbExecScript on Linux and
        # Windows, executeUpdate on iOS) writes before SQLite's message.
        msg = msg[len("SQL error: "):]
    low = msg.lower()
    if "constraint failed" in low or "constraint violation" in low or "not unique" in low:
        return IntegrityError(msg)
    if "datatype mismatch" in low:
        return IntegrityError(msg)
    # CPython picks the class by SQLite's result code, which reaches here only as
    # SQLite's text for it: SQLITE_NOTADB and SQLITE_CORRUPT are DatabaseError,
    # SQLITE_TOOBIG is DataError.
    if "file is not a database" in low or "database disk image is malformed" in low \
            or "malformed database schema" in low:
        return DatabaseError(msg)
    if "string or blob too big" in low:
        return DataError(msg)
    return OperationalError(msg)


def _skip_space(sql: str, i: int) -> int:
    n = len(sql)
    while i < n:
        c = sql[i]
        if c == "-" and sql.startswith("--", i):
            j = sql.find("\n", i)
            i = n if j < 0 else j + 1
        elif c == "/" and sql.startswith("/*", i):
            j = sql.find("*/", i + 2)
            i = n if j < 0 else j + 2
        elif c in " \t\r\n\f":
            i += 1
        else:
            break
    return i


def _first_word(sql: str) -> str:
    i = _skip_space(sql, 0)
    j = i
    n = len(sql)
    while j < n and (sql[j].isalpha() or sql[j] == "_"):
        j += 1
    return sql[i:j].upper()


def _ascii_upper(s: str) -> str:
    # Keywords and savepoint names compare ASCII letters only (sqlite3StrICmp).
    return "".join(chr(ord(c) - 32) if "a" <= c <= "z" else c for c in s)


def _lead_tokens(stmt: str, n: int):
    """The first n tokens of a statement, as (text, quoted): a keyword or name
    as written, a quoted or bracketed name unquoted. Comments and white space
    between tokens are skipped, and a ';' ends the statement."""
    out = []
    i = 0
    size = len(stmt)
    while len(out) < n:
        i = _skip_space(stmt, i)
        if i >= size or stmt[i] == ";":
            break
        c = stmt[i]
        if c == "[":
            j = stmt.find("]", i + 1)
            if j < 0:
                j = size
            out.append((stmt[i + 1:j], True))
            i = j + 1
        elif c == '"' or c == "'" or c == "`":
            parts = []
            j = i + 1
            while j < size:
                k = stmt.find(c, j)
                if k < 0:
                    parts.append(stmt[j:])
                    j = size
                    break
                parts.append(stmt[j:k])
                if k + 1 < size and stmt[k + 1] == c:
                    # A doubled quote is one quote of the name.
                    parts.append(c)
                    j = k + 2
                else:
                    j = k + 1
                    break
            out.append(("".join(parts), True))
            i = j
        elif c.isalnum() or c == "_" or c == "$" or ord(c) > 127:
            j = i + 1
            while j < size and (stmt[j].isalnum() or stmt[j] == "_" or stmt[j] == "$" or ord(stmt[j]) > 127):
                j += 1
            out.append((stmt[i:j], False))
            i = j
        else:
            out.append((c, False))
            i += 1
    return out


def _keyword(token, word: str) -> bool:
    return not token[1] and _ascii_upper(token[0]) == word


def _rollback_to(tokens) -> int:
    """Where the savepoint name of ROLLBACK [TRANSACTION [nm]] TO [SAVEPOINT] nm
    starts in tokens, or -1 for a ROLLBACK of the whole transaction."""
    i = 1
    if i < len(tokens) and _keyword(tokens[i], "TRANSACTION"):
        i += 1
        if i < len(tokens) and not _keyword(tokens[i], "TO"):
            i += 1
    return i + 1 if i < len(tokens) and _keyword(tokens[i], "TO") else -1


def _savepoint_name(stmt: str) -> str:
    """The savepoint a SAVEPOINT, RELEASE or ROLLBACK TO names, read where
    SQLite's grammar puts it -- SAVEPOINT nm, RELEASE [SAVEPOINT] nm,
    ROLLBACK [TRANSACTION] TO [SAVEPOINT] nm -- rather than as the last token,
    which a trailing comment would be; folded the way SQLite compares
    savepoint names."""
    tokens = _lead_tokens(stmt, 7)
    if not tokens:
        return ""
    i = _rollback_to(tokens) if _keyword(tokens[0], "ROLLBACK") else 1
    if i < 0:
        return ""
    if not _keyword(tokens[0], "SAVEPOINT") and i + 1 < len(tokens) and _keyword(tokens[i], "SAVEPOINT"):
        i += 1
    return _ascii_upper(tokens[i][0]) if i < len(tokens) else ""


def _skip_group(tokens, i: int) -> int:
    """The index after the parenthesized group that opens at tokens[i]."""
    depth = 0
    while i < len(tokens):
        text, quoted = tokens[i]
        if not quoted and text == "(":
            depth += 1
        elif not quoted and text == ")":
            depth -= 1
            if depth <= 0:
                return i + 1
        i += 1
    return i


# The pragmas whose program writes, so that sqlite3_stmt_readonly is false:
# _PRAGMAS_WRITING always, _PRAGMAS_SET_WRITING when given a value.
_PRAGMAS_WRITING = ("JOURNAL_MODE", "WAL_CHECKPOINT", "INCREMENTAL_VACUUM")
_PRAGMAS_SET_WRITING = ("USER_VERSION", "APPLICATION_ID", "SCHEMA_VERSION", "DEFAULT_CACHE_SIZE")


def _pragma_writes(tokens) -> bool:
    """Whether PRAGMA [schema.]name [= value | (value)], given the tokens after
    PRAGMA, is one SQLite calls a write: it sets a field of the database header,
    or changes or checkpoints the journal. Every other pragma changes only the
    connection or reads. auto_vacuum is taken as read-only: setting it writes only
    while the database is still empty."""
    if len(tokens) >= 3 and tokens[1] == (".", False):
        tokens = tokens[2:]
    if not tokens:
        return False
    name = _ascii_upper(tokens[0][0])
    if name in _PRAGMAS_WRITING:
        return True
    return name in _PRAGMAS_SET_WRITING and len(tokens) > 1 and tokens[1] in (("=", False), ("(", False))


# Statements SQLite calls read-only whatever follows their first word.
_READONLY_WORDS = ("SELECT", "VALUES", "COMMIT", "END", "ROLLBACK", "SAVEPOINT", "RELEASE",
                   "ATTACH", "DETACH")


def _readonly(stmt: str) -> bool:
    """Whether SQLite calls stmt read-only (sqlite3_stmt_readonly), which is
    what CPython's executemany() refuses: a query, and a statement that changes
    only the connection -- transaction control, but for BEGIN IMMEDIATE and
    EXCLUSIVE, which take the write lock, and ATTACH and DETACH. A WITH is read
    as its main statement and an EXPLAIN as the one it explains. A pragma is
    read-only unless _pragma_writes says otherwise; REINDEX, ANALYZE and VACUUM,
    which write whenever there is something to write, are not."""
    tokens = _lead_tokens(stmt, 2)
    if not tokens:
        # A blank statement prepares to no statement, which SQLite calls read-only.
        return True
    if _keyword(tokens[0], "WITH") or _keyword(tokens[0], "EXPLAIN"):
        # Every token: the main statement follows the common table expressions.
        tokens = _lead_tokens(stmt, len(stmt))
    i = 0
    if i < len(tokens) and _keyword(tokens[i], "EXPLAIN"):
        i += 1
        if i + 1 < len(tokens) and _keyword(tokens[i], "QUERY") and _keyword(tokens[i + 1], "PLAN"):
            i += 2
    if i < len(tokens) and _keyword(tokens[i], "WITH"):
        # WITH [RECURSIVE] name [(columns)] AS [NOT] [MATERIALIZED] (select), ...
        i += 1
        if i < len(tokens) and _keyword(tokens[i], "RECURSIVE"):
            i += 1
        while i < len(tokens):
            i += 1
            if i < len(tokens) and tokens[i] == ("(", False):
                i = _skip_group(tokens, i)
            i += 1
            if i < len(tokens) and _keyword(tokens[i], "NOT"):
                i += 1
            if i < len(tokens) and _keyword(tokens[i], "MATERIALIZED"):
                i += 1
            i = _skip_group(tokens, i)
            if i < len(tokens) and tokens[i] == (",", False):
                i += 1
            else:
                break
    if i >= len(tokens) or tokens[i][1]:
        return False
    word = _ascii_upper(tokens[i][0])
    if word == "BEGIN":
        return not (i + 1 < len(tokens)
                    and (_keyword(tokens[i + 1], "IMMEDIATE") or _keyword(tokens[i + 1], "EXCLUSIVE")))
    if word == "PRAGMA":
        return not _pragma_writes(_lead_tokens(stmt, i + 5)[i + 1:])
    return word in _READONLY_WORDS


_QUERY_WORDS =("SELECT", "PRAGMA", "WITH", "VALUES", "EXPLAIN")
_DML_WORDS = ("INSERT", "UPDATE", "DELETE", "REPLACE")
_PLAIN = (int, float, str, bytes)

# What _run needs to know about a scanned statement, by its text: the first
# word, whether it returns rows, and whether a ROLLBACK names a savepoint.
# Computed once per text for the reason _SCANNED is.
_KINDS = {}

# A cursor's rows when it has none. Never changed in place (the rows are only
# read), so every cursor shares this one.
_NO_ROWS = ()



def _plain_free():
    n = len(adapters)
    if _plain_state[1] != n:
        _plain_state[0] = all((t, PrepareProtocol) not in adapters for t in (int, str, float, bytes, type(None)))
        _plain_state[1] = n
    return _plain_state[0]


def _kind(stmt: str):
    k = _KINDS.get(stmt)
    if k is None:
        if len(_KINDS) >= _SCANNED_MAX:
            _KINDS.clear()
        word = _first_word(stmt)
        upper = stmt.upper()
        query = word in _QUERY_WORDS or " RETURNING " in (" " + upper.replace("\n", " ") + " ")
        if word == "BEGIN":
            control = 1
        elif word == "COMMIT" or word == "END":
            control = 2
        elif word == "SAVEPOINT":
            control = 4
        elif word == "RELEASE":
            control = 5
        elif word == "ROLLBACK":
            # Read as tokens: ROLLBACK TO"a" names a savepoint, and the "to"
            # of a comment does not.
            control = 6 if _rollback_to(_lead_tokens(stmt, 4)) > 0 else 3
        else:
            control = 0
        # (returns rows, transaction control 0-6, DML, DDL, INSERT/REPLACE, a query word)
        k = (query, control, word in _DML_WORDS, word in ("CREATE", "DROP", "ALTER"),
             word in ("INSERT", "REPLACE"), word in _QUERY_WORDS)
        _KINDS[stmt] = k
    return k


# _scan's answers by SQL text. An application runs the same few statements
# over and over, and CPython keeps a cache of prepared statements for the same
# reason (``cached_statements``); scanning character by character in Python
# was most of what a short statement cost. Callers only read the answer.
_SCANNED = {}
# The bound of _cn1sql's cache of plans, for its reason: texts seen once must not
# keep emptying the cache of the ones that repeat.
_SCANNED_MAX = 2048


def _scan(sql: str):
    """Splits off the first statement and finds its parameters.

    Answers (statement with every placeholder written as ``?``, the
    placeholders in order -- None for a bare ``?``, an int for ``?NNN``, a
    name for ``:name``, ``@name`` and ``$name`` -- the rest after the
    statement's ``;``, and whether the statement creates a trigger).
    """
    r = _SCANNED.get(sql)
    if r is None:
        if len(_SCANNED) >= _SCANNED_MAX:
            _SCANNED.clear()
        r = _scan_text(sql)
        _SCANNED[sql] = r
    return r


def _scan_text(sql: str):
    trigger = _first_word(sql) == "CREATE" and _is_trigger(sql)
    # ASCII, nearly every statement, is scanned by _cn1sql, to the letter as below;
    # it answers None for any other text.
    r = _cn1sql.scan(sql, trigger)
    if r is not None:
        return r
    out = []
    params = []
    n = len(sql)
    i = 0
    start = 0
    depth_begin = 0
    while i < n:
        c = sql[i]
        if c == "'" or c == '"' or c == "`" or c == "[":
            close = "]" if c == "[" else c
            j = i + 1
            while j < n:
                if sql[j] == close:
                    if close != "]" and j + 1 < n and sql[j + 1] == close:
                        j += 2
                        continue
                    break
                j += 1
            i = j + 1
            continue
        if c == "-" and sql.startswith("--", i):
            j = sql.find("\n", i)
            i = n if j < 0 else j + 1
            continue
        if c == "/" and sql.startswith("/*", i):
            j = sql.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if c.isalpha() or c == "_":
            j = i
            while j < n and (sql[j].isalnum() or sql[j] == "_"):
                j += 1
            if trigger:
                word = sql[i:j].upper()
                if word == "BEGIN" or word == "CASE":
                    depth_begin += 1
                elif word == "END":
                    depth_begin -= 1
            i = j
            continue
        if c == "?":
            out.append(sql[start:i])
            j = i + 1
            while j < n and sql[j].isdigit():
                j += 1
            params.append(int(sql[i + 1:j]) if j > i + 1 else None)
            out.append("?")
            start = j
            i = j
            continue
        if (c == ":" or c == "@" or c == "$") and i + 1 < n and (sql[i + 1].isalpha() or sql[i + 1] == "_"):
            out.append(sql[start:i])
            j = i + 1
            while j < n and (sql[j].isalnum() or sql[j] == "_"):
                j += 1
            params.append(sql[i + 1:j])
            out.append("?")
            start = j
            i = j
            continue
        if c == ";" and depth_begin <= 0:
            out.append(sql[start:i])
            return "".join(out), params, sql[i + 1:], trigger
        i += 1
    out.append(sql[start:])
    return "".join(out), params, "", trigger


def _is_trigger(sql: str) -> bool:
    words = []
    i = 0
    n = len(sql)
    while i < n and len(words) < 4:
        i = _skip_space(sql, i)
        j = i
        while j < n and (sql[j].isalnum() or sql[j] == "_"):
            j += 1
        if j == i:
            break
        words.append(sql[i:j].upper())
        i = j
    return "TRIGGER" in words


def _is_blank(sql: str) -> bool:
    return _skip_space(sql, 0) >= len(sql)


def complete_statement(statement):
    # Complete when every statement ends at a top-level ";". The "x" after
    # the text tells a terminated last statement (its rest is "x") from one
    # that runs to the end -- a trigger whose BEGIN has no END yet ends with
    # a ";" that is not its terminator.
    rest = statement
    while not _is_blank(rest):
        stmt, params, after, trig = _scan(rest + "\nx")
        if after == "":
            return False
        rest = after[:-2]
    return not _is_blank(statement)


class Row:
    """A result row indexable by position and, case-insensitively, by name."""

    def __init__(self, cursor, values):
        self._keys = tuple(d[0] for d in cursor.description)
        self._values = tuple(values)

    def keys(self):
        return list(self._keys)

    def __getitem__(self, key):
        if isinstance(key, str):
            low = key.lower()
            for i, k in enumerate(self._keys):
                if k.lower() == low:
                    return self._values[i]
            raise IndexError("No item with that key")
        return self._values[key]

    def __len__(self):
        return len(self._values)

    def __iter__(self):
        return iter(self._values)

    def __eq__(self, other):
        if not isinstance(other, Row):
            return NotImplemented
        return self._keys == other._keys and self._values == other._values

    def __ne__(self, other):
        r = self.__eq__(other)
        return r if r is NotImplemented else not r

    def __hash__(self):
        return hash(self._keys) ^ hash(self._values)

    def __repr__(self):
        return "<sqlite3.Row object>"


class Cursor:
    def __init__(self, connection):
        if not isinstance(connection, Connection):
            raise TypeError("argument 1 must be sqlite3.Connection")
        self.connection = connection
        self.arraysize = 1
        self.row_factory = None
        self.description = None
        self.rowcount = -1
        self.lastrowid = None
        self._rows = _NO_ROWS
        self._pos = 0
        self._closed = False
        self._inited = True

    def _check(self):
        if self._closed:
            raise ProgrammingError("Cannot operate on a closed cursor.")
        self.connection._check()

    def close(self):
        self._closed = True
        self._rows = _NO_ROWS

    def setinputsizes(self, sizes):
        pass

    def setoutputsize(self, size, column=None):
        pass

    def execute(self, sql, parameters=()):
        # The common call (a statement seen before, plain values) runs whole in
        # _cn1sql.execute; it answers None for anything it does not handle,
        # before changing anything, and the code below does the rest. A failure
        # comes back as the engine's message rather than raised, so this method
        # sets up no handler: a frame with one pays for it on every call.
        done = _fast_execute(self, sql, parameters)
        if done is self:
            return self
        if done is not None:
            self._clear()
            self.connection._after_failure()
            raise _engine_error(done, sql) from None
        # CPython reads its arguments first, then refuses a closed cursor or
        # connection, which counts no rows.
        if not isinstance(sql, str):
            raise TypeError("execute() argument 1 must be str, not " + type(sql).__name__)
        if self._closed or self.connection._closed:
            self.rowcount = -1
        self._check()
        stmt, names, rest, trig = _scan(sql)
        if not _is_blank(rest):
            self._clear()
            raise ProgrammingError("You can only execute one statement at a time.")
        self._run(stmt, names, parameters, False)
        if names.count(None) == len(names):
            query, control, dml, ddl, inserts, query_word = _kind(stmt)
            if not control and not ddl:
                _cn1sql.plan(sql, stmt, len(names), query, dml, inserts, query_word)
        return self

    def executemany(self, sql, seq_of_parameters):
        if not isinstance(sql, str):
            raise TypeError("executemany() argument 1 must be str, not " + type(sql).__name__)
        # In CPython's order: the parameters' iterator, then the statement, then
        # the implicit BEGIN, before the first row -- so a batch with no rows
        # still opens the transaction a DML statement opens.
        try:
            self._check()
            rows = iter(seq_of_parameters)
            self.description = None
            self._rows = _NO_ROWS
            self._pos = 0
            stmt, names, rest, trig = _scan(sql)
            if not _is_blank(rest):
                raise ProgrammingError("You can only execute one statement at a time.")
            # CPython prepares the statement before this test, so SQL that does not
            # parse raises its syntax error first. Nothing here prepares without
            # running, and such a statement is judged by its words.
            if _readonly(stmt):
                raise ProgrammingError("executemany() can only execute DML statements.")
            dml = _kind(stmt)[2]
            conn = self.connection
            if dml and conn._autocommit == LEGACY_TRANSACTION_CONTROL \
                    and conn._isolation_level is not None and not conn._in_transaction:
                conn._begin()
            total = 0
            pending = False
            for params in rows:
                if pending:
                    # The statement is still on the rows its RETURNING (or a pragma)
                    # gave, and CPython binds the next parameters to it as it is:
                    # their count and names are checked first, then SQLite refuses
                    # the first value, or CPython reports SQLite's last answer, the
                    # row, when the value is not one it binds. With nothing to bind
                    # it steps that statement past one row instead, running nothing
                    # again, and the step that finds no row left ends it.
                    values = self._bind(names, params)
                    if values:
                        try:
                            self._adapt(values[0])
                        except ProgrammingError:
                            raise DatabaseError("another row available") from None
                        raise InterfaceError("bad parameter or other API misuse")
                    self._pos += 1
                    if self._pos < len(self._rows):
                        continue
                    if dml:
                        total += len(self._rows)
                    self._rows = _NO_ROWS
                    self._pos = 0
                    pending = False
                    continue
                self._run(stmt, names, params, True)
                if self._rows:
                    pending = True
                elif self.rowcount > 0:
                    total += self.rowcount
        except Exception:
            # A call that fails counts no rows and leaves none to fetch.
            self.rowcount = -1
            self._rows = _NO_ROWS
            self._pos = 0
            raise
        # The rows a DML statement changed, and -1 for any other, as CPython counts.
        # The last parameters' RETURNING rows, if they gave any, are left to fetch.
        self.rowcount = total if dml else -1
        return self

    def executescript(self, sql_script):
        if not isinstance(sql_script, str):
            raise TypeError("executescript() argument must be str, not " + type(sql_script).__name__)
        self._check()
        conn = self.connection
        if conn._autocommit == LEGACY_TRANSACTION_CONTROL and conn._in_transaction:
            conn.commit()
        # CPython runs a script beside the cursor's own statement, so what the
        # last execute() left -- rowcount, description, the rows still to fetch,
        # lastrowid -- is all still there afterwards, whether the script ran or
        # failed.
        kept = (self.description, self.rowcount, self._rows, self._pos)
        try:
            rest = sql_script
            while not _is_blank(rest):
                stmt, names, rest, trig = _scan(rest)
                if _is_blank(stmt):
                    continue
                self._run(stmt, [], (), False, script=True)
        finally:
            self.description, self.rowcount, self._rows, self._pos = kept
        return self

    def _bind(self, names, parameters):
        t = type(parameters)
        if (t is list or t is tuple) and names and names.count(None) == len(names):
            # Only bare ? placeholders and a plain sequence, the common call: no names to look
            # up and nothing to renumber.
            if len(parameters) != len(names):
                raise ProgrammingError("Incorrect number of bindings supplied. The current statement uses %d, "
                                       "and there are %d supplied." % (len(names), len(parameters)))
            return parameters
        if not names:
            if parameters is None:
                raise ProgrammingError("parameters are of unsupported type")
            if isinstance(parameters, dict) or (hasattr(parameters, "keys") and hasattr(parameters, "__getitem__")
                                               and not isinstance(parameters, (list, tuple, Row))):
                return []
            try:
                ps = list(parameters)
            except TypeError:
                raise ProgrammingError("parameters are of unsupported type") from None
            if ps:
                raise ProgrammingError("Incorrect number of bindings supplied. The current statement uses 0, "
                                       "and there are %d supplied." % len(ps))
            return []
        named = [n for n in names if isinstance(n, str)]
        is_map = isinstance(parameters, dict) or (hasattr(parameters, "keys") and hasattr(parameters, "__getitem__")
                                                  and not isinstance(parameters, (list, tuple, Row)))
        values = []
        if named and is_map:
            for n in names:
                if not isinstance(n, str):
                    raise ProgrammingError("Binding %d has no name, but you supplied a dictionary (which has "
                                           "only names)." % (len(values) + 1))
                try:
                    values.append(parameters[n])
                except KeyError:
                    raise ProgrammingError("You did not supply a value for binding parameter :%s." % n) from None
            return values
        if is_map:
            raise ProgrammingError("Binding 1 has no name, but you supplied a dictionary (which has only names).")
        try:
            ps = list(parameters)
        except TypeError:
            raise ProgrammingError("parameters are of unsupported type") from None
        numbered = [n for n in names if isinstance(n, int)]
        if numbered:
            count = max(numbered)
            if len(ps) != count:
                raise ProgrammingError("Incorrect number of bindings supplied. The current statement uses %d, "
                                       "and there are %d supplied." % (count, len(ps)))
            nxt = 1
            for n in names:
                k = n if isinstance(n, int) else nxt
                values.append(ps[k - 1])
                nxt = k + 1
            return values
        if len(ps) != len(names):
            raise ProgrammingError("Incorrect number of bindings supplied. The current statement uses %d, "
                                   "and there are %d supplied." % (len(names), len(ps)))
        return ps

    def _adapt(self, v):
        if v is None or type(v) in (int, float, str, bytes):
            a = adapters.get((type(v), PrepareProtocol))
            return v if a is None else a(v)
        a = adapters.get((type(v), PrepareProtocol))
        if a is not None:
            return a(v)
        conform = getattr(v, "__conform__", None)
        if conform is not None:
            r = conform(PrepareProtocol)
            if r is not None:
                return r
        if isinstance(v, (bytearray, memoryview)):
            return bytes(v)
        if isinstance(v, bool):
            return int(v)
        if isinstance(v, int):
            return int(v)
        if isinstance(v, float):
            return float(v)
        if isinstance(v, str):
            return str(v)
        if isinstance(v, bytes):
            return bytes(v)
        raise ProgrammingError("Error binding parameter %d: type '%s' is not supported"
                               % (0, type(v).__name__))

    def _clear(self):
        # What a failed execute leaves in CPython: no description, no rows to
        # fetch and a rowcount of -1. lastrowid stays as it was.
        self.description = None
        self.rowcount = -1
        self._rows = _NO_ROWS
        self._pos = 0

    def _run(self, stmt, names, parameters, many, script=False):
        conn = self.connection
        if conn._begin_pending:
            conn._resume()
        # Cleared before anything can fail, binding included, so a failure
        # leaves what _clear does (written out: this runs for every row).
        self.description = None
        self.rowcount = -1
        self._rows = _NO_ROWS
        self._pos = 0
        values = self._bind(names, parameters)
        bound = None
        if _plain_free():
            # No adapter for a storage type (the default ones are for dates), and every value
            # is one: binds as it is.
            bound = _cn1sql.plain(values)
        if bound is None:
            bound = []
            for i, v in enumerate(values):
                try:
                    bound.append(self._adapt(v))
                except ProgrammingError:
                    raise ProgrammingError("Error binding parameter %d: type '%s' is not supported"
                                           % (i + 1, type(v).__name__)) from None
            bound = tuple(bound)
        query, control, dml, ddl, inserts, query_word = _kind(stmt)
        if control:
            if control == 1:
                # A BEGIN's mode (DEFERRED, IMMEDIATE, EXCLUSIVE) is not passed on:
                # Codename One's Database.beginTransaction() takes none, and each
                # port opens the transaction its platform opens. One connection,
                # which is what an application holds, cannot tell them apart.
                conn._begin()
            elif control == 2:
                conn._commit_raw()
            elif control == 3:
                conn._rollback_raw()
            else:
                conn._savepoint(control, stmt, bound)
            self.description = None
            self.rowcount = -1
            return
        # A script's statements run as written: CPython's executescript never
        # opens an implicit transaction, so an INSERT in one autocommits.
        if not script and dml and conn._autocommit == LEGACY_TRANSACTION_CONTROL \
                and conn._isolation_level is not None and not conn._in_transaction:
            conn._begin()
        try:
            cols, rows, changes, rowid = _cn1sql.run(conn._handle, stmt, bound, query)
        except OSError as e:
            conn._after_failure()
            raise _engine_error(e, stmt) from None
        if ddl:
            conn._decltypes = {}
        if cols:
            self.description = tuple((self._colname(c), None, None, None, None, None, None) for c in cols)
            rows = self._convert(stmt, cols, rows)
            if dml:
                # A RETURNING clause's rows. SQLite counts the statement's changes
                # when it finishes, which in CPython is the fetch that hands out the
                # last row: rowcount is 0 until then. Kept as a tuple, which tells
                # fetchone and fetchall to set it, and which the runtime's fetch fast
                # path leaves to them (its execute keeps the rows the same way).
                # The statement itself has ended, as an engine runs one to its end,
                # so commit() succeeds here where CPython's refuses a statement in
                # progress, and total_changes already counts it.
                self._rows = tuple(rows)
                self.rowcount = 0
            else:
                self._rows = rows
                self.rowcount = -1 if query_word else len(rows)
        else:
            self.description = None
            self.rowcount = changes if dml else -1
        # Only execute() sets it: executemany() and executescript() leave it as it
        # was, as CPython's do. CPython's execute() copies the connection's last
        # insert id after every statement, so after a SELECT a cursor can show
        # another cursor's insert; this keeps the documented contract instead
        # (set by an INSERT or REPLACE), which needs no call into the engine for
        # every other statement.
        if inserts and not many and not script:
            self.lastrowid = rowid

    def _colname(self, name):
        if self.connection.detect_types & PARSE_COLNAMES:
            k = name.find(" [")
            if k >= 0 and name.endswith("]"):
                return name[:k]
        return name

    def _convert(self, stmt, cols, rows):
        conn = self.connection
        convs = [None] * len(cols)
        if conn.detect_types:
            decl = conn._declared(stmt) if conn.detect_types & PARSE_DECLTYPES else {}
            for i, c in enumerate(cols):
                kind = None
                if conn.detect_types & PARSE_COLNAMES:
                    k = c.find(" [")
                    if k >= 0 and c.endswith("]"):
                        kind = c[k + 2:-1]
                if kind is None and decl:
                    kind = decl.get(c.lower())
                if kind is not None:
                    kind = kind.split("(")[0].strip().split(" ")[0]
                    convs[i] = converters.get(kind.upper())
        tf = conn.text_factory
        if tf is str and not any(convs):
            # The rows already are tuples of the storage values: nothing to do.
            return rows
        out = []
        for row in rows:
            vals = list(row)
            for i, v in enumerate(vals):
                f = convs[i]
                if f is not None and v is not None:
                    if isinstance(v, str):
                        v = v.encode("utf-8")
                    elif not isinstance(v, bytes):
                        v = str(v).encode("ascii")
                    vals[i] = f(v)
                elif isinstance(v, str) and tf is not str:
                    b = v.encode("utf-8")
                    vals[i] = b if tf is bytes else tf(b)
            out.append(tuple(vals))
        return out

    def _make(self, values):
        rf = self.row_factory
        if rf is None:
            rf = self.connection.row_factory
        if rf is None:
            return values
        return rf(self, values)

    def fetchone(self):
        r = _fast_fetchone(self)
        if r is not None:
            return r
        self._check()
        rows = self._rows
        if self._pos >= len(rows):
            return None
        r = rows[self._pos]
        self._pos += 1
        if self._pos == len(rows) and type(rows) is tuple:
            # The last of a RETURNING clause's rows (see _run).
            self.rowcount = len(rows)
        return self._make(r)

    def fetchmany(self, size=None):
        if size is None:
            size = self.arraysize
        out = []
        while len(out) < size:
            r = self.fetchone()
            if r is None:
                break
            out.append(r)
        return out

    def fetchall(self):
        # fetchone's checks once for the whole rest, not once per row.
        self._check()
        rows = self._rows
        pos = self._pos
        self._pos = len(rows)
        rest = rows[pos:]
        if type(rows) is tuple:
            # No rows, or a RETURNING clause's (see _run), whose last fetched sets
            # rowcount. Either way the answer is a list.
            rest = list(rest)
            if rows:
                self.rowcount = len(rows)
        rf = self.row_factory
        if rf is None:
            rf = self.connection.row_factory
        if rf is None:
            return rest
        return [rf(self, r) for r in rest]

    def __iter__(self):
        return self

    def __next__(self):
        r = _fast_fetchone(self)
        if r is not None:
            return r
        r = self.fetchone()
        if r is None:
            raise StopIteration
        return r


class Connection:
    def __init__(self, database, timeout=5.0, detect_types=0, isolation_level="", check_same_thread=True,
                 factory=None, cached_statements=128, uri=False, *, autocommit=LEGACY_TRANSACTION_CONTROL):
        name = database
        if hasattr(name, "__fspath__"):
            name = name.__fspath__()
        if isinstance(name, bytes):
            name = name.decode("utf-8")
        if uri:
            name = _from_uri(name)
        if autocommit not in (True, False, LEGACY_TRANSACTION_CONTROL):
            raise ValueError("autocommit must be True, False, or sqlite3.LEGACY_TRANSACTION_CONTROL")
        self.detect_types = detect_types
        self.row_factory = None
        self.text_factory = str
        self._in_transaction = False
        # Set when, under autocommit False, the engine refused the BEGIN that
        # opens the next transaction: the next statement takes it (see _resume).
        self._begin_pending = False
        # The names of the open savepoints, outermost first, while a SAVEPOINT
        # opened the transaction; None otherwise (see _savepoint).
        self._savepoints = None
        self._isolation_level = isolation_level
        self._autocommit = autocommit
        self._decltypes = {}
        self._closed = False
        name = _resolve(name)
        try:
            self._handle = _cn1sql.open(name)
        except OSError as e:
            raise OperationalError("unable to open database file") from None
        # What the engine had changed before this connection ran anything: Android
        # writes its locale table when it opens a database. The read takes a look at
        # the schema, so a file that is not a database refuses it, as does one another
        # connection holds locked; such an open wrote nothing, and CPython's connect()
        # succeeds there, so this one does too.
        try:
            self._changes_base = self._engine_total_changes()
        except Error:
            self._changes_base = 0
        self.Warning = Warning
        self.Error = Error
        self.InterfaceError = InterfaceError
        self.DatabaseError = DatabaseError
        self.DataError = DataError
        self.OperationalError = OperationalError
        self.IntegrityError = IntegrityError
        self.InternalError = InternalError
        self.ProgrammingError = ProgrammingError
        self.NotSupportedError = NotSupportedError
        if autocommit is False:
            self._restart()

    def _check(self):
        if self._closed:
            raise ProgrammingError("Cannot operate on a closed database.")

    # These answer only while the connection is open, as CPython's do.
    @property
    def in_transaction(self):
        self._check()
        return self._in_transaction

    @property
    def total_changes(self):
        self._check()
        return self._engine_total_changes() - self._changes_base

    def _engine_total_changes(self):
        # SQLite's own count, as CPython reads it: rows a trigger or a foreign key
        # action changed are in it, and a statement led by WITH is. Android has no
        # sqlite3_total_changes(), so it is read with SQL, and where every statement
        # fails (a file that is not a database, a lock held past the busy timeout)
        # this read fails the same way, where CPython's answers. An engine runs a
        # statement to its end before answering, so a RETURNING statement's changes
        # are in it at once, where CPython's count has them from the fetch of the
        # last row.
        try:
            cols, rows, ch, rid = _cn1sql.run(self._handle, "SELECT total_changes()", (), True)
        except OSError as e:
            raise _engine_error(e) from None
        return rows[0][0]

    @property
    def isolation_level(self):
        self._check()
        return self._isolation_level

    @isolation_level.setter
    def isolation_level(self, value):
        if value is not None and str(value).upper() not in ("", "DEFERRED", "IMMEDIATE", "EXCLUSIVE"):
            raise ValueError("isolation_level string must be '', 'DEFERRED', 'IMMEDIATE', or 'EXCLUSIVE'")
        self._isolation_level = value
        if value is None:
            # CPython commits whatever the autocommit mode, so under False the
            # transaction ends and the next begins (and a closed connection
            # refuses here, in commit()).
            self.commit()

    @property
    def autocommit(self):
        self._check()
        return self._autocommit

    @autocommit.setter
    def autocommit(self, value):
        self._check()
        if value not in (True, False, LEGACY_TRANSACTION_CONTROL):
            raise ValueError("autocommit must be True, False, or sqlite3.LEGACY_TRANSACTION_CONTROL")
        # The mode first, as CPython sets it: a commit that fails leaves it True.
        self._autocommit = value
        self._begin_pending = False
        if value is True and self._in_transaction:
            self._commit_raw()
        elif value is False and not self._in_transaction:
            self._restart()

    def _begin(self):
        if self._in_transaction:
            raise OperationalError("cannot start a transaction within a transaction")
        try:
            _cn1sql.begin(self._handle)
        except OSError as e:
            raise _engine_error(e) from None
        self._in_transaction = True

    def _commit_raw(self):
        if not self._in_transaction:
            raise OperationalError("cannot commit - no transaction is active")
        try:
            _cn1sql.commit(self._handle)
        except OSError as e:
            failed = _engine_error(e)
            # Whether the transaction outlives a commit that failed depends on
            # the engine. SQLite keeps it, so a commit refused as locked can be
            # tried again, and the server's Database does too; the device ports
            # roll it back (Database.abandonFailedCommit). Ask, rather than
            # assume either: left True over an ended one, rollback() failed and
            # the next INSERT got no implicit BEGIN and committed at once. Under
            # autocommit False the next begins, as the mode always has one
            # open; that is also what CPython shows, the failed one still open.
            # Every path to the engine's COMMIT comes here: commit(), the
            # context manager, the autocommit setter and a COMMIT statement.
            if not _cn1sql.in_transaction(self._handle):
                self._in_transaction = False
                self._savepoints = None
                if self._autocommit is False:
                    self._restart()
            raise failed from None
        self._in_transaction = False
        self._savepoints = None

    def _restart(self):
        # Under autocommit False a transaction opens as the last one ends. A BEGIN the
        # engine refuses (on Android it is EXCLUSIVE, and another connection may hold
        # the lock) is taken before the next statement instead, which is where
        # CPython's deferred BEGIN meets a lock too. What ended did end, so the call
        # that ended it succeeds, and no INSERT commits on its own meanwhile.
        try:
            self._begin()
        except Error:
            self._begin_pending = True

    def _resume(self):
        # The BEGIN _restart could not take, taken before the next statement,
        # commit() or rollback(). Refused again, it is raised, and the statement
        # waits for the one after.
        if self._autocommit is False and not self._in_transaction:
            self._begin()
        self._begin_pending = False

    def _rollback_raw(self):
        if not self._in_transaction:
            raise OperationalError("cannot rollback - no transaction is active")
        try:
            _cn1sql.rollback(self._handle)
        except OSError as e:
            failed = _engine_error(e)
            self._after_failure()
            raise failed from None
        self._in_transaction = False
        self._savepoints = None

    def _after_failure(self):
        # ON CONFLICT ROLLBACK, RAISE(ROLLBACK) or a full disk ends the transaction
        # as the statement fails. Taken for open, the next INSERT would get no
        # BEGIN, commit at once and outlive the rollback. Android's engine tells
        # only when asked to end it, so _rollback_raw asks here again.
        if self._in_transaction and not _cn1sql.in_transaction(self._handle):
            self._in_transaction = False
            self._savepoints = None

    def _rollback_open(self):
        # Quiet where the transaction turns out to have ended, as CPython's is.
        try:
            self._rollback_raw()
        except Error:
            if self._in_transaction:
                raise

    def _savepoint(self, control, stmt, bound):
        # SAVEPOINT, RELEASE and ROLLBACK TO run as written, and in_transaction
        # follows what they did to the engine, which is what CPython's reads
        # (sqlite3_get_autocommit): a savepoint outside a transaction opens
        # one, and releasing the savepoint that opened it commits it. Kept as
        # a flag, a savepoint left it False, so the next INSERT or UPDATE got
        # an implicit BEGIN inside the open transaction and the engine refused
        # it -- SQLAlchemy's Session.begin_nested() on a session with nothing
        # written yet. These statements never get a plan (they are control),
        # so the fast path, which keeps no names, never runs one.
        try:
            _cn1sql.run(self._handle, stmt, bound, False)
        except OSError as e:
            raise _engine_error(e, stmt) from None
        name = _savepoint_name(stmt)
        opened = self._savepoints
        if control == 4:
            if not self._in_transaction:
                self._in_transaction = True
                self._savepoints = [name]
            elif opened is not None:
                opened.append(name)
            return
        if opened is None:
            # Inside a transaction a BEGIN opened, no release ends it.
            return
        i = len(opened) - 1
        while i >= 0 and opened[i] != name:
            i -= 1
        if i < 0:
            return
        if control == 5:
            # A release takes the savepoints inside it too; the outermost
            # one's commits the transaction it opened.
            del opened[i:]
            if not opened:
                self._in_transaction = False
                self._savepoints = None
        else:
            # ROLLBACK TO keeps the savepoint it names, and drops the ones inside it.
            del opened[i + 1:]

    def _declared(self, stmt):
        """The declared column types of the one table a query reads from."""
        words = stmt.replace("\n", " ").replace("\t", " ").split()
        table = None
        for i, w in enumerate(words):
            if w.upper() == "FROM" and i + 1 < len(words):
                table = words[i + 1].strip("`\"[];,()")
                if i + 2 < len(words) and words[i + 2].upper() == "JOIN":
                    return {}
                break
        if not table:
            return {}
        if table in self._decltypes:
            return self._decltypes[table]
        try:
            cols, rows, ch, rid = _cn1sql.run(self._handle, "PRAGMA table_info(\"%s\")"
                                              % table.replace('"', '""'), (), True)
        except OSError:
            rows = []
        decl = {}
        for r in rows:
            decl[str(r[1]).lower()] = str(r[2]) if r[2] is not None else ""
        decl = {k: v for k, v in decl.items() if v}
        self._decltypes[table] = decl
        return decl

    def cursor(self, factory=Cursor):
        self._check()
        return factory(self)

    def execute(self, sql, parameters=()):
        # CPython calls self.cursor(), which a subclass may override. A plain
        # Connection skips that call: Cursor.execute checks the connection
        # itself and raises the same error for a closed one.
        if type(self) is Connection:
            return Cursor(self).execute(sql, parameters)
        return self.cursor().execute(sql, parameters)

    def executemany(self, sql, parameters):
        return self.cursor().executemany(sql, parameters)

    def executescript(self, sql_script):
        return self.cursor().executescript(sql_script)

    def commit(self):
        self._check()
        # With autocommit True, commit() and rollback() do nothing, as CPython's
        # do: a transaction that a BEGIN or a SAVEPOINT opened is the SQL's to
        # end. The context manager calls them, so it leaves it open too.
        if self._autocommit is True:
            return
        if self._autocommit is False:
            if self._begin_pending:
                self._resume()
            # COMMIT and then BEGIN, as CPython runs them. The COMMIT runs even
            # with no transaction open -- a COMMIT in the SQL ended it -- so that
            # case raises, and nothing begins (a commit that failed began the
            # next itself, in _commit_raw).
            self._commit_raw()
            self._restart()
        elif self._in_transaction:
            self._commit_raw()

    def rollback(self):
        self._check()
        if self._autocommit is True:
            return
        if self._autocommit is False:
            if self._begin_pending:
                self._resume()
            # As commit() does: ROLLBACK, refused with none open, then BEGIN.
            self._rollback_raw()
            self._restart()
        elif self._in_transaction:
            self._rollback_open()

    def close(self):
        if self._closed:
            return
        if self._autocommit is False and self._in_transaction:
            self._rollback_open()
        self._closed = True
        _cn1sql.close(self._handle)

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        if self._closed:
            raise ProgrammingError("Cannot operate on a closed database.")
        if exc_type is None:
            try:
                self.commit()
            except BaseException:
                # A commit that failed is rolled back, as CPython's context
                # manager does, and its error is the one raised; a rollback
                # that fails too raises its own, over it.
                self.rollback()
                raise
        else:
            self.rollback()
        return False

    def iterdump(self):
        """The SQL that recreates the database, as CPython's iterdump writes it."""
        yield "BEGIN TRANSACTION;"
        cols, rows, ch, rid = _cn1sql.run(
            self._handle, "SELECT name, type, sql FROM sqlite_master WHERE sql NOT NULL AND type == 'table' "
                          "ORDER BY name", (), True)
        sequence = False
        for name, kind, sql in rows:
            if name == "sqlite_sequence":
                yield "DELETE FROM \"sqlite_sequence\";"
                sequence = True
                continue
            elif name == "sqlite_stat1":
                yield "ANALYZE \"sqlite_master\";"
            elif name.startswith("sqlite_"):
                continue
            else:
                yield "%s;" % sql
            qname = name.replace('"', '""')
            c2, info, x, y = _cn1sql.run(self._handle, "PRAGMA table_info(\"%s\")" % qname, (), True)
            names = [str(r[1]) for r in info]
            q = "SELECT 'INSERT INTO \"%s\" VALUES(' || %s || ')' FROM \"%s\";" % (
                qname, "||','||".join("quote(\"%s\")" % n.replace('"', '""') for n in names), qname)
            c3, data, x, y = _cn1sql.run(self._handle, q[:-1], (), True)
            for r in data:
                yield "%s;" % r[0]
        cols, rows, ch, rid = _cn1sql.run(
            self._handle, "SELECT name, type, sql FROM sqlite_master WHERE sql NOT NULL AND type IN "
                          "('index', 'trigger', 'view') ORDER BY name", (), True)
        for name, kind, sql in rows:
            yield "%s;" % sql
        if sequence:
            c4, seq, x, y = _cn1sql.run(self._handle, "SELECT name, seq FROM sqlite_sequence", (), True)
            for name, seq_value in seq:
                yield "INSERT INTO \"sqlite_sequence\" VALUES('%s',%d);" % (name.replace("'", "''"), seq_value)
        yield "COMMIT;"

    def create_function(self, name, narg, func, *, deterministic=False):
        self._check()
        if func is None:
            # Removing a function needs the engine's own hook; none of the
            # platforms offers it, so a removed name stays callable.
            return
        if not _cn1sql.create_function(self._handle, name, narg, func):
            raise NotSupportedError("user-defined SQL functions are not supported on this platform")

    def create_aggregate(self, name, n_arg, aggregate_class):
        raise NotSupportedError("user-defined aggregates are not supported on this platform")

    def create_window_function(self, name, num_params, aggregate_class):
        raise NotSupportedError("user-defined window functions are not supported on this platform")

    def create_collation(self, name, callable):
        raise NotSupportedError("user-defined collations are not supported on this platform")

    def set_authorizer(self, authorizer_callback):
        raise NotSupportedError("authorizers are not supported on this platform")

    def set_progress_handler(self, progress_handler, n):
        if progress_handler is not None:
            raise NotSupportedError("progress handlers are not supported on this platform")

    def set_trace_callback(self, trace_callback):
        if trace_callback is not None:
            raise NotSupportedError("trace callbacks are not supported on this platform")

    def enable_load_extension(self, enabled):
        raise NotSupportedError("extensions cannot be loaded on this platform")

    def load_extension(self, path, *, entrypoint=None):
        raise NotSupportedError("extensions cannot be loaded on this platform")

    def backup(self, target, *, pages=-1, progress=None, name="main", sleep=0.25):
        raise NotSupportedError("backup is not supported on this platform")

    def blobopen(self, table, column, row, *, readonly=False, name="main"):
        raise NotSupportedError("blob I/O is not supported on this platform")

    def interrupt(self):
        pass


def _from_uri(uri):
    if not uri.startswith("file:"):
        raise OperationalError("unable to open database file")
    rest = uri[5:]
    query = ""
    if "?" in rest:
        rest, query = rest.split("?", 1)
    if rest.startswith("//"):
        rest = rest[2:]
        k = rest.find("/")
        rest = rest[k:] if k >= 0 else ""
    for part in query.split("&"):
        if part == "mode=memory":
            return ":memory:"
    return rest or ":memory:"


def _resolve(name):
    """A relative file name against the working directory, once os.chdir has
    moved it away from where the process started, as CPython opens it."""
    if name in ("", ":memory:") or name.startswith("/"):
        return name
    import io as _io
    if _io._cwd is None or _io._cwd == _io._cn1fs.home():
        return name
    return _io._abspath(name)


def connect(database, timeout=5.0, detect_types=0, isolation_level="", check_same_thread=True,
            factory=Connection, cached_statements=128, uri=False, *, autocommit=LEGACY_TRANSACTION_CONTROL):
    return factory(database, timeout, detect_types, isolation_level, check_same_thread, None,
                   cached_statements, uri, autocommit=autocommit)

# What _cn1sql.execute needs to decide, as _plain_free does, that no adapter
# applies, and to recognize the default text factory and transaction mode.
_cn1sql.setup(adapters, tuple((t, PrepareProtocol) for t in (int, str, float, bytes, type(None))), str,
              LEGACY_TRANSACTION_CONTROL)
