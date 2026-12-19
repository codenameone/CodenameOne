/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

/*
 * SQLite persistence for server-side binaries, straight onto the engine the
 * translator already bundles (-Dcn1.sqlite=true drops cn1_sqlite3.c and the
 * amalgamation into the source root). Not com.codename1.db.Database, which routes
 * every call through CodenameOneImplementation.
 *
 * Handles are pointers cast to JAVA_LONG; 0 means "not open", so a failed open
 * needs nothing freed. The prepare/step/finalize cycle is exposed rather than
 * hidden behind an exec-string, because parameter binding is what keeps user data
 * out of the SQL text.
 */
#include "cn1_globals.h"
#include <stdio.h>
#include <string.h>
#ifndef _WIN32
#include <unistd.h> /* CN1_RESUME_THREAD expands to usleep */
#endif
/*
 * Built as stubs when the engine is left out (CN1_BACKEND_SQLITE=0), rather than
 * dropped from the build. A native whose C symbol is absent takes its JAVA method
 * with it -- see BytecodeMethod.isMethodUsedByNative -- so removing this file
 * would make Db.open link fine and do nothing. openImpl returning 0 is the "could
 * not open" answer Db already handles, so a program built without the engine gets
 * a clean IOException naming the path instead of silence.
 */
#ifdef CN1_BACKEND_NO_SQLITE

JAVA_LONG com_codename1_backend_Db_openImpl___java_lang_String_R_long(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT path) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_closeImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    return 0;
}

JAVA_OBJECT com_codename1_backend_Db_errorImpl___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    return newStringFromCString(threadStateData,
            "this binary was built without SQLite (CN1_BACKEND_SQLITE=0)");
}

JAVA_LONG com_codename1_backend_Db_prepareImpl___long_java_lang_String_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT sql) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_bindStringImpl___long_int_java_lang_String_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index, JAVA_OBJECT value) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_bindLongImpl___long_int_long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index, JAVA_LONG value) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_bindDoubleImpl___long_int_double_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index, JAVA_DOUBLE value) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_bindNullImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_bindBlobImpl___long_int_byte_1ARRAY_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index, JAVA_OBJECT value) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_stepImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
    return -1;
}

JAVA_INT com_codename1_backend_Db_stepInlineImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
    return -1;
}

JAVA_INT com_codename1_backend_Db_parameterCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_columnCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
    return 0;
}

JAVA_OBJECT com_codename1_backend_Db_columnNameImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return JAVA_NULL;
}

JAVA_INT com_codename1_backend_Db_reprepareCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
    return 0;
}

JAVA_INT com_codename1_backend_Db_columnTypeImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return 5; /* TYPE_NULL */
}

JAVA_OBJECT com_codename1_backend_Db_columnStringImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return JAVA_NULL;
}

JAVA_LONG com_codename1_backend_Db_columnLongImpl___long_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return 0;
}

JAVA_DOUBLE com_codename1_backend_Db_columnDoubleImpl___long_int_R_double(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return 0;
}

JAVA_OBJECT com_codename1_backend_Db_columnBlobImpl___long_int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt, JAVA_INT index) {
    return JAVA_NULL;
}

JAVA_VOID com_codename1_backend_Db_finalizeImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
}

JAVA_VOID com_codename1_backend_Db_resetImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmt) {
}

JAVA_INT com_codename1_backend_Db_changesImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    return 0;
}

JAVA_LONG com_codename1_backend_Db_lastInsertRowIdImpl___long_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    return 0;
}

/* SQL functions written in Java need the engine; without it none can be made. */
JAVA_INT com_codename1_backend_Db_createFunctionImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT name, JAVA_INT argc, JAVA_INT id) {
    return 1; /* SQLITE_ERROR */
}
JAVA_INT com_codename1_backend_Db_valueTypeImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) { return 5; }
JAVA_LONG com_codename1_backend_Db_valueLongImpl___long_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) { return 0; }
JAVA_DOUBLE com_codename1_backend_Db_valueDoubleImpl___long_int_R_double(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) { return 0; }
JAVA_OBJECT com_codename1_backend_Db_valueTextImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) { return JAVA_NULL; }
JAVA_OBJECT com_codename1_backend_Db_valueBlobImpl___long_int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) { return JAVA_NULL; }
JAVA_VOID com_codename1_backend_Db_resultNullImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx) { }
JAVA_VOID com_codename1_backend_Db_resultLongImpl___long_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_LONG v) { }
JAVA_VOID com_codename1_backend_Db_resultDoubleImpl___long_double(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_DOUBLE v) { }
JAVA_VOID com_codename1_backend_Db_resultTextImpl___long_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_OBJECT v) { }
JAVA_VOID com_codename1_backend_Db_resultBlobImpl___long_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_OBJECT v) { }
JAVA_VOID com_codename1_backend_Db_resultErrorImpl___long_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_OBJECT v) { }

#else

#include "cn1_sqlite3.h"

/*
 * Every call that can touch the disk or wait on a lock -- open, prepare (it reads
 * the schema), step, close (it checkpoints) -- runs through cn1BackendOffload: on
 * a virtual thread the pool runs it while the caller is PARKED, so a slow query or
 * a busy_timeout wait does not hold the host and every request scheduled there.
 * The engine is built SQLITE_THREADSAFE=1 (cn1_sqlite3.c), so a connection may be
 * driven from a pool thread; Db's gate keeps it to one call at a time.
 *
 * Strings are converted BEFORE the offload (a job may not touch the heap) and the
 * buffer stringToUTF8 returns belongs to the calling virtual thread's own state,
 * which nothing else writes while it is parked.
 */
typedef void (*cn1OffloadFn)(void* arg);
void cn1BackendOffload(cn1OffloadFn fn, void* arg);

struct cn1DbJob {
    const char* text;
    sqlite3* db;
    sqlite3_stmt* stmt;
    int rc;
    long long nanos; /* how long sqlite3_step itself took */
};

static void cn1DbOpenJob(void* p) {
    struct cn1DbJob* j = (struct cn1DbJob*)p;
    j->rc = sqlite3_open(j->text, &j->db);
    if(j->rc != SQLITE_OK && j->db != NULL) {
        /* sqlite3_open allocates a handle even on failure so the error can be read;
           close it here rather than leaking one per failed open. */
        sqlite3_close(j->db);
        j->db = NULL;
    }
}

static void cn1DbCloseJob(void* p) {
    struct cn1DbJob* j = (struct cn1DbJob*)p;
    j->rc = sqlite3_close(j->db);
}

static void cn1DbPrepareJob(void* p) {
    struct cn1DbJob* j = (struct cn1DbJob*)p;
    j->rc = sqlite3_prepare_v2(j->db, j->text, -1, &j->stmt, NULL);
}

#ifndef _WIN32
#include <time.h>
static long long cn1DbNowNanos(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000000000LL + ts.tv_nsec;
}
#else
static long long cn1DbNowNanos(void) { return 0; }
#endif

static void cn1DbStepJob(void* p) {
    struct cn1DbJob* j = (struct cn1DbJob*)p;
    long long start = cn1DbNowNanos();
    j->rc = sqlite3_step(j->stmt);
    j->nanos = cn1DbNowNanos() - start;
}

/*
 * WHICH STEPS GO TO THE I/O POOL. Measured: one pool round trip per
 * sqlite3_step made a 10,000-row SELECT 15-25x slower than the inline call,
 * because a cached row costs a microsecond and the hop costs tens of them.
 * Offloading every step is therefore wrong, and so is offloading none -- a sort,
 * an aggregate or a cold scan can hold one step for seconds.
 *
 * So a statement's FIRST step (sqlite3_stmt_busy is false: never stepped since
 * prepare or reset) always goes to the pool: that is where a sort, a GROUP BY or
 * an aggregate does all of its work. Every later step runs inline as long as the
 * previous one of the same statement finished under CN1_DB_INLINE_STEP_NANOS,
 * and goes back to the pool as soon as one did not. The worst a host can be held
 * is one step that turned slow after a fast one.
 *
 * The hint table is a direct-mapped cache per host thread, keyed by the
 * statement's address. A miss, a collision or a reused address only picks the
 * other path for one step; it can never make a step wrong.
 */
#define CN1_DB_INLINE_STEP_NANOS 100000LL
#define CN1_DB_STEP_HINTS 64
struct cn1DbStepHint {
    sqlite3_stmt* stmt;
    int fast;
};
#ifndef _WIN32
static __thread struct cn1DbStepHint cn1DbStepHints[CN1_DB_STEP_HINTS];
#else
static struct cn1DbStepHint cn1DbStepHints[CN1_DB_STEP_HINTS];
#endif

static struct cn1DbStepHint* cn1DbHintFor(sqlite3_stmt* stmt) {
    return &cn1DbStepHints[((uintptr_t)stmt >> 4) % CN1_DB_STEP_HINTS];
}

JAVA_LONG com_codename1_backend_Db_openImpl___java_lang_String_R_long(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT path) {
    struct cn1DbJob job;
    const char* p = path == JAVA_NULL ? NULL : stringToUTF8(threadStateData, path);
    if(p == NULL) {
        return 0;
    }
    memset(&job, 0, sizeof(job));
    job.text = p;
    CN1_YIELD_THREAD;
    cn1BackendOffload(cn1DbOpenJob, &job);
    CN1_RESUME_THREAD;
    if(job.rc != SQLITE_OK || job.db == NULL) {
        return 0;
    }
    return (JAVA_LONG)(intptr_t)job.db;
}

JAVA_INT com_codename1_backend_Db_closeImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    struct cn1DbJob job;
    sqlite3* db = (sqlite3*)(intptr_t)handle;
    if(db == NULL) {
        return 0;
    }
    memset(&job, 0, sizeof(job));
    job.db = db;
    CN1_YIELD_THREAD;
    cn1BackendOffload(cn1DbCloseJob, &job);
    CN1_RESUME_THREAD;
    return job.rc == SQLITE_OK ? 0 : -1;
}

JAVA_OBJECT com_codename1_backend_Db_errorImpl___long_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    sqlite3* db = (sqlite3*)(intptr_t)handle;
    const char* msg = db == NULL ? "database is not open" : sqlite3_errmsg(db);
    /* sqlite3_errmsg quotes the offending SQL, so this carries the app's text. */
    return msg == NULL ? JAVA_NULL
            : newStringFromUtf8Len(threadStateData, msg, (int)strlen(msg));
}

JAVA_LONG com_codename1_backend_Db_prepareImpl___long_java_lang_String_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT sql) {
    struct cn1DbJob job;
    sqlite3* db = (sqlite3*)(intptr_t)handle;
    const char* text = sql == JAVA_NULL ? NULL : stringToUTF8(threadStateData, sql);
    if(db == NULL || text == NULL) {
        return 0;
    }
    memset(&job, 0, sizeof(job));
    job.db = db;
    job.text = text;
    CN1_YIELD_THREAD;
    cn1BackendOffload(cn1DbPrepareJob, &job);
    CN1_RESUME_THREAD;
    if(job.rc != SQLITE_OK) {
        return 0;
    }
    return (JAVA_LONG)(intptr_t)job.stmt;
}

JAVA_INT com_codename1_backend_Db_bindStringImpl___long_int_java_lang_String_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index, JAVA_OBJECT value) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    if(stmt == NULL) {
        return SQLITE_MISUSE;
    }
    if(value == JAVA_NULL) {
        return sqlite3_bind_null(stmt, index);
    }
    /* THE ENCODED LENGTH, not -1. A Java string may contain U+0000 -- a JSON value
       carrying one reaches here intact -- and getBytes("UTF-8") encodes it as a
       single zero byte, so -1 made sqlite stop there and persist only the prefix.
       Nothing reported an error: the row was written, just short, and the Java SE
       arm stored the whole value, so the two arms disagreed about what was saved.
       The reading side has always passed sqlite3_column_bytes(); this is the same
       length, on the way in.

       sqlite3_prepare_v2 above keeps -1 deliberately, and the JAVA side refuses a
       statement holding a NUL so that this stays safe. A truncated statement is
       USUALLY incomplete and rejected, but not always: cutting "... WHERE id='1'"
       before " AND owner='bob'" leaves a complete statement missing its
       authorization clause. The refusal makes that unreachable rather than
       improbable.

       SQLITE_TRANSIENT: the scratch buffer stringToUTF8Len returns is reused by the
       next conversion on this thread, so sqlite must take its own copy. */
    JAVA_INT textLength = 0;
    const char* text = stringToUTF8Len(threadStateData, value, &textLength);
    return sqlite3_bind_text(stmt, index, text, textLength, SQLITE_TRANSIENT);
}

JAVA_INT com_codename1_backend_Db_bindLongImpl___long_int_long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index, JAVA_LONG value) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    if(stmt == NULL) {
        return SQLITE_MISUSE;
    }
    return sqlite3_bind_int64(stmt, index, (sqlite3_int64)value);
}

JAVA_INT com_codename1_backend_Db_bindDoubleImpl___long_int_double_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index, JAVA_DOUBLE value) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    if(stmt == NULL) {
        return SQLITE_MISUSE;
    }
    return sqlite3_bind_double(stmt, index, value);
}

JAVA_INT com_codename1_backend_Db_bindNullImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    if(stmt == NULL) {
        return SQLITE_MISUSE;
    }
    return sqlite3_bind_null(stmt, index);
}

/* 1 = a row is available, 0 = finished, -1 = error. */
JAVA_INT com_codename1_backend_Db_stepImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    struct cn1DbJob job;
    struct cn1DbStepHint* hint;
    int rc;
    if(stmt == NULL) {
        return -1;
    }
    memset(&job, 0, sizeof(job));
    job.stmt = stmt;
    hint = cn1DbHintFor(stmt);
    CN1_YIELD_THREAD;
    /* Inline only for a READ-ONLY statement already part-way through its rows:
       a write can meet a lock and sleep in the busy handler for the whole busy
       timeout, holding every virtual thread on this host. A reader mid-iteration
       holds its snapshot and does not wait on a lock. */
    if(sqlite3_stmt_busy(stmt) && sqlite3_stmt_readonly(stmt)
            && hint->stmt == stmt && hint->fast) {
        cn1DbStepJob(&job);
    } else {
        cn1BackendOffload(cn1DbStepJob, &job);
    }
    CN1_RESUME_THREAD;
    hint->stmt = stmt;
    hint->fast = job.nanos < CN1_DB_INLINE_STEP_NANOS;
    rc = job.rc;
    if(rc == SQLITE_ROW) {
        return 1;
    }
    if(rc == SQLITE_DONE) {
        return 0;
    }
    return -1;
}

/*
 * stepImpl ON THE CALLING THREAD, for a connection with SQL functions written in
 * Java (createFunctionImpl). Such a function is called from inside sqlite3_step,
 * and cn1BackendJavaFunction re-enters the VM on the thread it runs on -- which
 * on the offload pool is no VM thread at all, so it would read another thread's
 * state or none. The thread is yielded as stepImpl yields it, so the collector
 * runs meanwhile; the function resumes it while it runs Java.
 */
JAVA_INT com_codename1_backend_Db_stepInlineImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    int rc;
    if(stmt == NULL) {
        return -1;
    }
    CN1_YIELD_THREAD;
    rc = sqlite3_step(stmt);
    CN1_RESUME_THREAD;
    if(rc == SQLITE_ROW) {
        return 1;
    }
    if(rc == SQLITE_DONE) {
        return 0;
    }
    return -1;
}

/*
 * How many placeholders the prepared statement has.
 *
 * SQLite leaves an unbound parameter as NULL and says nothing, so a caller that
 * passed fewer values than the SQL has placeholders committed a row it did not
 * write -- where the Java SE JDBC arm throws for the same call. The count is what
 * lets the Java side refuse it before stepping.
 */
JAVA_INT com_codename1_backend_Db_parameterCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    return stmt == NULL ? 0 : sqlite3_bind_parameter_count(stmt);
}

JAVA_INT com_codename1_backend_Db_columnCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    return stmt == NULL ? 0 : sqlite3_column_count(stmt);
}

/* How many times SQLite has re-prepared the statement for a schema change. Db
   keeps a cached statement's decoded column names while this is unchanged; an
   address of a name could be reused for a different name after a re-prepare. */
JAVA_INT com_codename1_backend_Db_reprepareCountImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    return stmt == NULL ? 0 : sqlite3_stmt_status(stmt, SQLITE_STMTSTATUS_REPREPARE, 0);
}

JAVA_OBJECT com_codename1_backend_Db_columnNameImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    const char* name = stmt == NULL ? NULL : sqlite3_column_name(stmt, index);
    /* UTF-8, as SQLite returns it: a column alias may be any text the app wrote. */
    return name == NULL ? JAVA_NULL
            : newStringFromUtf8Len(threadStateData, name, (int)strlen(name));
}

/* Mirrors SQLITE_INTEGER/FLOAT/TEXT/BLOB/NULL as 1..5. */
JAVA_INT com_codename1_backend_Db_columnTypeImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    return stmt == NULL ? 5 : sqlite3_column_type(stmt, index);
}

JAVA_OBJECT com_codename1_backend_Db_columnStringImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    const unsigned char* text = stmt == NULL ? NULL : sqlite3_column_text(stmt, index);
    /* DECODED as UTF-8, which is what SQLite stores, and with the column's own
       length rather than strlen -- a TEXT value may contain a NUL byte and strlen
       would hand back the prefix. newStringFromCString, which this used to call,
       is the GENERATED-LITERAL reader: it widens each byte, so "cafe" with an
       e-acute came back as two characters, and it expands ~~uXXXX, so a stored
       value could inject UTF-16 code units of its own choosing. */
    return text == NULL ? JAVA_NULL
            : newStringFromUtf8Len(threadStateData, (const char*)text,
                                   sqlite3_column_bytes(stmt, index));
}

JAVA_LONG com_codename1_backend_Db_columnLongImpl___long_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    return stmt == NULL ? 0 : (JAVA_LONG)sqlite3_column_int64(stmt, index);
}

JAVA_DOUBLE com_codename1_backend_Db_columnDoubleImpl___long_int_R_double(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    return stmt == NULL ? 0 : sqlite3_column_double(stmt, index);
}

JAVA_INT com_codename1_backend_Db_bindBlobImpl___long_int_byte_1ARRAY_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index, JAVA_OBJECT value) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    JAVA_ARRAY arr;
    if(stmt == NULL) {
        return SQLITE_MISUSE;
    }
    if(value == JAVA_NULL) {
        return sqlite3_bind_null(stmt, index);
    }
    arr = (JAVA_ARRAY)value;
    /* SQLITE_TRANSIENT: sqlite copies, so the array may be collected or moved the
       moment this returns. */
    return sqlite3_bind_blob(stmt, index, (const void*)(JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(arr),
                             (int)arr->length, SQLITE_TRANSIENT);
}

JAVA_OBJECT com_codename1_backend_Db_columnBlobImpl___long_int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle, JAVA_INT index) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    const void* data;
    int length;
    JAVA_OBJECT arr;
    if(stmt == NULL) {
        return JAVA_NULL;
    }
    /* sqlite3_column_bytes must be called AFTER sqlite3_column_blob: the blob call
       is what performs any needed type conversion, and the length is only correct
       once it has. */
    data = sqlite3_column_blob(stmt, index);
    length = sqlite3_column_bytes(stmt, index);
    if(data == NULL) {
        length = 0;
    }
    arr = allocArray(threadStateData, length, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    if(length > 0) {
        memcpy((JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(arr), data, (size_t)length);
    }
    return arr;
}

JAVA_VOID com_codename1_backend_Db_finalizeImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    if(stmt != NULL) {
        sqlite3_finalize(stmt);
    }
}

/* Readies a cached statement for its next use: back to the start, and the
 * bound values released (a large blob would otherwise stay held by it). */
JAVA_VOID com_codename1_backend_Db_resetImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG stmtHandle) {
    sqlite3_stmt* stmt = (sqlite3_stmt*)(intptr_t)stmtHandle;
    if(stmt != NULL) {
        sqlite3_reset(stmt);
        sqlite3_clear_bindings(stmt);
    }
}

JAVA_INT com_codename1_backend_Db_changesImpl___long_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    sqlite3* db = (sqlite3*)(intptr_t)handle;
    return db == NULL ? 0 : sqlite3_changes(db);
}

JAVA_LONG com_codename1_backend_Db_lastInsertRowIdImpl___long_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle) {
    sqlite3* db = (sqlite3*)(intptr_t)handle;
    return db == NULL ? 0 : (JAVA_LONG)sqlite3_last_insert_rowid(db);
}

/*
 * SQL functions written in Java (Database.createFunction). SQLite calls the
 * trampoline on the thread stepping the statement, which hands the call to
 * Db.callFunction -- a static Java method taking (long ctx, int id, int argc,
 * long argv) that reads the arguments and sets the result through the natives
 * below. The id is the function's slot in Db's table; the engine holds no Java
 * object. Naming callFunction here is also what keeps it in the binary.
 *
 * sqlite3_step runs with the thread YIELDED (stepImpl), so the collector may be
 * running while the engine is inside a step: the thread is resumed before any
 * Java runs and yielded again before control goes back to the engine.
 */
extern JAVA_VOID com_codename1_backend_Db_callFunction___long_int_int_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_INT id, JAVA_INT argc, JAVA_LONG argv);

static void cn1BackendJavaFunction(sqlite3_context* c, int argc, sqlite3_value** v) {
    struct ThreadLocalData* threadStateData = getThreadLocalData();
    CN1_RESUME_THREAD; // cn1-parking-helper: sqlite callback: the caller (stepImpl) is yielded around sqlite3_step; resume for the Java call, re-yield before returning to the engine
    com_codename1_backend_Db_callFunction___long_int_int_long(threadStateData, (JAVA_LONG)(intptr_t)c,
            (JAVA_INT)(intptr_t)sqlite3_user_data(c), argc, (JAVA_LONG)(intptr_t)v);
    CN1_YIELD_THREAD; // cn1-parking-helper: re-yields for stepImpl, which resumes after sqlite3_step returns
}

JAVA_INT com_codename1_backend_Db_createFunctionImpl___long_byte_1ARRAY_int_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG handle, JAVA_OBJECT name, JAVA_INT argc, JAVA_INT id) {
    sqlite3* db = (sqlite3*)(intptr_t)handle;
    JAVA_ARRAY arr = (JAVA_ARRAY)name;
    char buf[256];
    int n;
    if(db == NULL || name == JAVA_NULL || arr->length <= 0 || arr->length > 255) {
        return SQLITE_MISUSE;
    }
    /* The name arrives as UTF-8 bytes, NUL-free (Db checks), so the copy is the
       whole name. */
    n = (int)arr->length;
    memcpy(buf, CN1_ARRAY_DATA(arr), n);
    buf[n] = 0;
    return sqlite3_create_function_v2(db, buf, argc, SQLITE_UTF8, (void*)(intptr_t)id,
            id < 0 ? NULL : cn1BackendJavaFunction, NULL, NULL, NULL);
}

JAVA_INT com_codename1_backend_Db_valueTypeImpl___long_int_R_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) {
    return sqlite3_value_type(((sqlite3_value**)(intptr_t)argv)[i]);
}

JAVA_LONG com_codename1_backend_Db_valueLongImpl___long_int_R_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) {
    return (JAVA_LONG)sqlite3_value_int64(((sqlite3_value**)(intptr_t)argv)[i]);
}

JAVA_DOUBLE com_codename1_backend_Db_valueDoubleImpl___long_int_R_double(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) {
    return sqlite3_value_double(((sqlite3_value**)(intptr_t)argv)[i]);
}

JAVA_OBJECT com_codename1_backend_Db_valueTextImpl___long_int_R_java_lang_String(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) {
    sqlite3_value* value = ((sqlite3_value**)(intptr_t)argv)[i];
    const unsigned char* text = sqlite3_value_text(value);
    /* Decoded with the value's own length, as columnStringImpl does: TEXT may
       contain a NUL. */
    return text == NULL ? JAVA_NULL
            : newStringFromUtf8Len(threadStateData, (const char*)text, sqlite3_value_bytes(value));
}

JAVA_OBJECT com_codename1_backend_Db_valueBlobImpl___long_int_R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG argv, JAVA_INT i) {
    sqlite3_value* value = ((sqlite3_value**)(intptr_t)argv)[i];
    const void* data = sqlite3_value_blob(value);
    int length = sqlite3_value_bytes(value);
    JAVA_OBJECT arr;
    if(data == NULL) {
        length = 0;
    }
    arr = allocArray(threadStateData, length, &class_array1__JAVA_BYTE, sizeof(JAVA_ARRAY_BYTE), 1);
    if(length > 0) {
        memcpy(CN1_ARRAY_DATA((JAVA_ARRAY)arr), data, length);
    }
    return arr;
}

JAVA_VOID com_codename1_backend_Db_resultNullImpl___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx) {
    sqlite3_result_null((sqlite3_context*)(intptr_t)ctx);
}

JAVA_VOID com_codename1_backend_Db_resultLongImpl___long_long(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_LONG v) {
    sqlite3_result_int64((sqlite3_context*)(intptr_t)ctx, (sqlite3_int64)v);
}

JAVA_VOID com_codename1_backend_Db_resultDoubleImpl___long_double(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_DOUBLE v) {
    sqlite3_result_double((sqlite3_context*)(intptr_t)ctx, v);
}

/* SQLITE_TRANSIENT throughout: SQLite copies, so the array may be collected or
   moved the moment these return. */
JAVA_VOID com_codename1_backend_Db_resultTextImpl___long_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_OBJECT v) {
    JAVA_ARRAY arr = (JAVA_ARRAY)v;
    sqlite3_result_text((sqlite3_context*)(intptr_t)ctx, (const char*)CN1_ARRAY_DATA(arr),
            (int)arr->length, SQLITE_TRANSIENT);
}

JAVA_VOID com_codename1_backend_Db_resultBlobImpl___long_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_OBJECT v) {
    JAVA_ARRAY arr = (JAVA_ARRAY)v;
    sqlite3_result_blob((sqlite3_context*)(intptr_t)ctx, (const void*)CN1_ARRAY_DATA(arr),
            (int)arr->length, SQLITE_TRANSIENT);
}

JAVA_VOID com_codename1_backend_Db_resultErrorImpl___long_byte_1ARRAY(CODENAME_ONE_THREAD_STATE, JAVA_LONG ctx, JAVA_OBJECT v) {
    JAVA_ARRAY arr = (JAVA_ARRAY)v;
    sqlite3_result_error((sqlite3_context*)(intptr_t)ctx, (const char*)CN1_ARRAY_DATA(arr), (int)arr->length);
}

#endif /* CN1_BACKEND_NO_SQLITE */
