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
package com.codename1.impl.javase;

import com.codename1.security.AuthenticationOptions;
import com.codename1.security.BiometricError;
import com.codename1.security.BiometricException;
import com.codename1.security.Biometrics;
import com.codename1.security.SecureStorage;
import com.codename1.io.Log;
import com.codename1.util.AsyncResource;
import com.codename1.util.AsyncResult;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.prefs.BackingStoreException;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import com.codename1.security.vault.Protection;
import com.codename1.security.vault.ProtectionReport;

/**
 * Simulator backing for {@link SecureStorage}. Reads gate behind the
 * {@link Biometrics} prompt (which the simulator menu controls); writes
 * persist to {@code java.util.prefs} so values survive a JVM restart.
 *
 * <p>The non-prompting tier is <em>obfuscation, not security</em>. It encrypts
 * with a key derived from the OS user account plus a per-node random salt, both
 * of which live on the same machine as the ciphertext -- anything running as
 * this user can recover the plaintext. Its job is to keep API keys out of
 * cleartext in the project tree during simulator runs, which is exactly what
 * the base-class contract promises for the desktop. Device platforms back the
 * same API with real hardware-held keys.</p>
 */
public final class JavaSESecureStorage extends SecureStorage {

    private static final String NODE = "com.codename1.simulator.secureStorage";
    private static final String PLAIN_NODE = "com.codename1.simulator.secureStorage.plain";
    private static final String SALT_KEY = "__cn1_salt";
    private static final String VALUE_PREFIX = "v_";
    private static final int GCM_TAG_BITS = 128;
    private static final int PBKDF2_ROUNDS = 120000;

    private final java.util.prefs.Preferences prefs;
    private final java.util.prefs.Preferences plainPrefs;
    private final JavaSEBiometrics biometrics;
    private SecretKey plainKey;

    JavaSESecureStorage(JavaSEBiometrics biometrics) {
        this.biometrics = biometrics;
        this.prefs = java.util.prefs.Preferences.userRoot().node(NODE);
        this.plainPrefs = java.util.prefs.Preferences.userRoot().node(PLAIN_NODE);
    }

    /**
     * Creates an entry under a lock every process of this application takes, so two cannot both
     * create one.
     *
     * <p>The inherited implementation checks and then writes, which is two operations: two
     * simulator runs of the same project doing their first managed open can both find nothing
     * stored, generate different keys and each overwrite the other, after which the database is
     * encrypted with a key that no longer exists. Reading back afterwards does not close that --
     * both callers read their own write.</p>
     *
     * <p>So the decision happens inside a file lock, which is the one mutual exclusion the JVM
     * offers between processes rather than between threads. Preferences is read again inside it
     * through {@code sync()}: this store caches per process, so without that the check would ask
     * a copy taken before the other process wrote.</p>
     *
     * @param account the account to create
     * @param value the value to store when there is none
     * @return the value now stored, which may be another process's, or null if it could not be
     *   stored
     */
    @Override
    public String setIfAbsent(String account, String value) {
        if (account == null || value == null) {
            return null;
        }
        File lockFile = lockFileFor(account);
        if (lockFile == null) {
            // Nowhere to put the lock, which is not a reason to write blindly: the inherited
            // behaviour is still the best available, and it says what it does and does not hold.
            return super.setIfAbsent(account, value);
        }
        RandomAccessFile handle = null;
        FileLock lock = null;
        try {
            handle = new RandomAccessFile(lockFile, "rw");
            // Blocking, not tryLock: a caller that cannot take the lock has to wait for whoever
            // holds it rather than proceed as though the entry were absent.
            lock = handle.getChannel().lock();
            try {
                plainPrefs.sync();
            } catch (BackingStoreException cannotRefresh) {
                // Answered from this process's copy, which is what the inherited path does anyway.
                Log.e(cannotRefresh);
            }
            String existing = get(account);
            if (existing != null) {
                return existing;
            }
            return set(account, value) ? value : null;
        } catch (IOException cannotLock) {
            Log.e(cannotLock);
            return super.setIfAbsent(account, value);
        } finally {
            if (lock != null) {
                try {
                    lock.release();
                } catch (IOException ignored) {
                    Log.e(ignored);
                }
            }
            if (handle != null) {
                try {
                    handle.close();
                } catch (IOException ignored) {
                    Log.e(ignored);
                }
            }
        }
    }

    /**
     * The file every process of this application locks to create this account.
     *
     * <p>Named from the application and the account, so one project's first open does not block
     * another's, and kept in the temporary directory because it holds nothing: the lock is the
     * file's existence being opened, not its contents.</p>
     */
    private File lockFileFor(String account) {
        String dir = System.getProperty("java.io.tmpdir");
        if (dir == null || dir.length() == 0) {
            return null;
        }
        File locks = new File(dir, "cn1-securestorage-locks");
        if (!locks.isDirectory() && !locks.mkdirs()) {
            return null;
        }
        // The shared naming, so two accounts that differ cannot share a lock. It matters less
        // here than it does for the ports whose file IS the gate -- a shared lock here only
        // serialises two creates that need not have waited for each other, rather than refusing
        // one of them -- but there is no reason for this to be the one place that hashes.
        return new File(locks, gateName(account) + ".lock");
    }

    /// Records that this application has taken its own copy of a shared entry.
    private void markAdopted(java.util.prefs.Preferences shared, String key) {
        java.util.prefs.Preferences mine = appNode(shared);
        mine.putBoolean(key + "-adopted", true);
        try {
            mine.flush();
        } catch (BackingStoreException cannotMark) {
            // Worst case this project adopts again, which is the same value.
            Log.e(cannotMark);
        }
    }

    /// Whether this application has already taken its copy.
    private boolean isAdopted(java.util.prefs.Preferences shared, String key) {
        return appNode(shared).getBoolean(key + "-adopted", false);
    }

    /**
     * The node this application's entries live in, under the shared one.
     *
     * <p>The simulator runs every project on one machine under one OS user, and this class kept
     * every account in one fixed Preferences node -- so two projects that both asked for a managed
     * key under the same alias read each other's key, and forgetting it in either one removed the
     * only copy either had. The device ports are separated by an OS sandbox; here the separation
     * has to be written down.</p>
     *
     * <p>Resolved per call rather than in the constructor: this object is built while the port is
     * coming up, before {@code Display} can answer what the application is, and an answer cached
     * from that moment would name every project the same thing.</p>
     */
    private java.util.prefs.Preferences appNode(java.util.prefs.Preferences shared) {
        return shared.node(applicationNamespace(launcherPackage()));
    }

    /**
     * The package of the class the simulator was launched with, or null if there is none.
     *
     * <p>Preferred over asking {@code Display}, because this object is built while the port is
     * still coming up: {@code Display} answers {@code package_name} from this very property once
     * it is running, so this is the same identity a moment earlier.</p>
     */
    private static String launcherPackage() {
        String mainClass = System.getProperty("MainClass", null);
        if (mainClass == null) {
            return null;
        }
        int lastDot = mainClass.lastIndexOf('.');
        return lastDot > 0 ? mainClass.substring(0, lastDot) : mainClass;
    }

    /**
     * Moves an entry an earlier run left in the shared node into this application's own.
     *
     * <p>The value moves as it is: the salt behind the key stays in the shared node, so ciphertext
     * written before this split still decrypts with the same key afterwards. Written to the new
     * place before it is dropped from the old one, because for a managed database key this entry
     * is the only copy there is.</p>
     *
     * @param shared the node entries used to live in
     * @param key the preference key
     * @return the value, or null when there was nothing to adopt
     */
    private String adoptSharedEntry(java.util.prefs.Preferences shared, String key) {
        if (isAdopted(shared, key)) {
            return null;
        }
        String stored = shared.get(key, null);
        if (stored == null) {
            return null;
        }
        java.util.prefs.Preferences mine = appNode(shared);
        mine.put(key, stored);
        try {
            mine.flush();
        } catch (BackingStoreException cannotCopy) {
            // The value is still readable where it was, which is what the caller is given.
            Log.e(cannotCopy);
        }
        // The shared entry stays. Removing it would take it from every other project that had the
        // same account under this OS user -- which is precisely the sharing the per-application
        // node is separating -- so a project that upgrades later can still find its key. The mark
        // below is what stops this one reading it again once it has its own copy.
        markAdopted(shared, key);
        return stored;
    }

    @Override
    public AsyncResource<String> get(final String reason, final String account) {
        final AsyncResource<String> result = new AsyncResource<String>();
        String mine = appNode(prefs).get(account, null);
        if (mine == null) {
            mine = adoptSharedEntry(prefs, account);
        }
        final String stored = mine;
        if (stored == null) {
            result.error(new BiometricException(BiometricError.UNKNOWN,
                    "No secure storage entry for account: " + account));
            return result;
        }
        AsyncResource<Boolean> auth = biometrics.authenticate(
                new AuthenticationOptions().setReason(reason));
        auth.onResult(new AsyncResult<Boolean>() {
            @Override
            public void onReady(Boolean ok, Throwable err) {
                if (err != null) {
                    result.error(err);
                } else {
                    result.complete(stored);
                }
            }
        });
        return result;
    }

    @Override
    public AsyncResource<Boolean> set(final String reason, final String account, final String value) {
        final AsyncResource<Boolean> result = new AsyncResource<Boolean>();
        if (!biometrics.canAuthenticate()) {
            result.error(new BiometricException(BiometricError.NOT_AVAILABLE,
                    "Simulator: biometrics not enabled for secure storage write"));
            return result;
        }
        appNode(prefs).put(account, value);
        result.complete(Boolean.TRUE);
        return result;
    }

    @Override
    public AsyncResource<Boolean> remove(String reason, String account) {
        AsyncResource<Boolean> result = new AsyncResource<Boolean>();
        appNode(prefs).remove(account);
        // Marked rather than removed, so a project that has not upgraded keeps its own copy.
        markAdopted(prefs, account);
        result.complete(Boolean.TRUE);
        return result;
    }

    @Override
    public void setKeychainAccessGroup(String group) {
        // No-op in the simulator.
    }

    // --- Non-prompting tier ------------------------------------------------

    /// What the simulator's non-prompting tier provides, which is less than it looks.
    ///
    /// The value is encrypted under a key derived from the OS user account and kept in
    /// `Preferences`. That keeps it out of the project tree and off a casual grep; it is not a key
    /// store, the derivation is reproducible by anything running as the same user, and this class
    /// has always described itself as obfuscation rather than security.
    ///
    /// Reporting it as encrypted at rest would make [com.codename1.security.vault.VaultOptions]
    /// requirements pass in the simulator and fail on a device, which is the wrong way round for
    /// a check whose whole purpose is to fail early.
    @Override
    public ProtectionReport protection() {
        return ProtectionReport.builder()
                .set(Protection.PERSISTENT, true)
                .set(Protection.ENCRYPTED_AT_REST, false)
                .set(Protection.NON_EXTRACTABLE_KEY, false)
                .set(Protection.OS_PROTECTED, false)
                .set(Protection.HARDWARE_BACKED, false)
                .set(Protection.USER_VERIFICATION, false)
                .set(Protection.ISOLATED_FROM_APPLICATION_CODE, false)
                .build();
    }

    @Override
    public boolean set(String account, String value) {
        if (account == null || value == null) {
            return false;
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, plainKey());
            byte[] enc = c.doFinal(value.getBytes("UTF-8"));
            Base64.Encoder b64 = Base64.getEncoder();
            putLong(appNode(plainPrefs), VALUE_PREFIX + account,
                    b64.encodeToString(c.getIV()) + ":" + b64.encodeToString(enc));
            // The shared entry stays for the projects that have not upgraded, and this one stops
            // consulting it.
            markAdopted(plainPrefs, VALUE_PREFIX + account);
            // flush(), and its outcome is this method's answer. Preferences writes back
            // on its own schedule, so returning true said the secret was stored while it
            // was still only in memory -- and the simulator is killed abruptly all the
            // time, by the run button and by the IDE. The same reasoning as the Android
            // tier committing rather than applying: a write that reports success has to
            // have happened.
            appNode(plainPrefs).flush();
            plainPrefs.flush();
            return true;
        } catch (Exception e) {
            Log.e(e);
            return false;
        }
    }

    @Override
    public int entryState(String account) {
        if (account == null) {
            return ENTRY_UNKNOWN;
        }
        // The stored string, not the decrypted value: an entry whose ciphertext will not decrypt
        // still exists, and reporting it absent is what would let a caller overwrite it.
        if (appNode(plainPrefs).get(VALUE_PREFIX + account, null) != null) {
            return ENTRY_PRESENT;
        }
        // Absent here is not absent: an earlier run wrote it in the shared node, and reporting
        // nothing is what would have ManagedKeys generate a second key over a database the first
        // one encrypted. Once this project has its own copy the shared entry is somebody else's.
        if (isAdopted(plainPrefs, VALUE_PREFIX + account)) {
            return ENTRY_ABSENT;
        }
        return plainPrefs.get(VALUE_PREFIX + account, null) != null ? ENTRY_PRESENT : ENTRY_ABSENT;
    }

    @Override
    public String get(String account) {
        if (account == null) {
            return null;
        }
        String stored = getLong(appNode(plainPrefs), VALUE_PREFIX + account);
        if (stored == null) {
            stored = adoptSharedEntry(plainPrefs, VALUE_PREFIX + account);
        }
        if (stored == null) {
            return null;
        }
        int sep = stored.indexOf(':');
        if (sep < 0) {
            return null;
        }
        try {
            Base64.Decoder b64 = Base64.getDecoder();
            byte[] iv = b64.decode(stored.substring(0, sep));
            byte[] enc = b64.decode(stored.substring(sep + 1));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, plainKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(c.doFinal(enc), "UTF-8");
        } catch (Exception e) {
            Log.e(e);
            return null;
        }
    }

    @Override
    public boolean remove(String account) {
        if (account == null) {
            return false;
        }
        removeParts(appNode(plainPrefs), VALUE_PREFIX + account);
        appNode(plainPrefs).remove(VALUE_PREFIX + account);
        // Marked rather than removed, for the same reason the adoption copies it.
        markAdopted(plainPrefs, VALUE_PREFIX + account);
        try {
            appNode(plainPrefs).flush();
            // Same for the removal, and it matters more: this is the credential a logout
            // clears, so an unflushed deletion is one that comes back on the next launch.
            plainPrefs.flush();
        } catch (BackingStoreException e) {
            Log.e(e);
            return false;
        }
        return true;
    }

    /// What an entry split over several holds in place of its value: this, then the count.
    /// A stored value is `<base64 iv>:<base64 ciphertext>`, whose separator comes after 16
    /// characters, so it can never begin with this.
    private static final String PARTS_MARK = "parts:";

    /// Stores `value` under `key`, split over `key#0`, `key#1`... when it is longer than
    /// `java.util.prefs.Preferences` takes in one entry (8192 characters). An encrypted
    /// value past that -- a post-quantum key pair is one -- was refused with an
    /// IllegalArgumentException, so it was never stored at all: every read then found
    /// nothing and the caller made a new one, a new device identity on each launch.
    private static void putLong(java.util.prefs.Preferences node, String key, String value) {
        removeParts(node, key);
        int max = java.util.prefs.Preferences.MAX_VALUE_LENGTH;
        if (value.length() <= max) {
            node.put(key, value);
            return;
        }
        int count = (value.length() + max - 1) / max;
        for (int i = 0; i < count; i++) {
            node.put(key + "#" + i, value.substring(i * max, Math.min(value.length(), (i + 1) * max)));
        }
        node.put(key, PARTS_MARK + count);
    }

    /// The value [#putLong] stored under `key`, joined again; null when it, or any of its
    /// parts, is missing.
    private static String getLong(java.util.prefs.Preferences node, String key) {
        String stored = node.get(key, null);
        if (stored == null || !stored.startsWith(PARTS_MARK)) {
            return stored;
        }
        int count = partCount(stored);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < count; i++) {
            String part = node.get(key + "#" + i, null);
            if (part == null) {
                return null;
            }
            b.append(part);
        }
        return count > 0 ? b.toString() : null;
    }

    // the parts of a split entry under `key`, if it is one
    private static void removeParts(java.util.prefs.Preferences node, String key) {
        String stored = node.get(key, null);
        if (stored != null && stored.startsWith(PARTS_MARK)) {
            int count = partCount(stored);
            for (int i = 0; i < count; i++) {
                node.remove(key + "#" + i);
            }
        }
    }

    private static int partCount(String stored) {
        try {
            return Integer.parseInt(stored.substring(PARTS_MARK.length()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Derives (or returns) the key the non-prompting tier encrypts with.
     *
     * <p>Locked on the class, not on the instance. {@code JavaSEPort.getSecureStorage()}
     * creates its singleton without synchronization, so two threads making the first call
     * concurrently each get their own {@code JavaSESecureStorage} -- and an instance lock
     * then serializes nothing. Both would find the shared salt missing, generate different
     * ones, and write values encrypted under different keys before one salt overwrote the
     * other in the same Preferences node; whichever lost is permanently undecryptable. The
     * salt and the node are process-wide, so the lock has to be too.</p>
     */
    private SecretKey plainKey() throws Exception {
        synchronized (KEY_LOCK) {
            return plainKeyLocked();
        }
    }

    /** The salt is shared by every instance in the process, so the lock is as well. */
    private static final Object KEY_LOCK = new Object();

    private SecretKey plainKeyLocked() throws Exception {
        if (plainKey != null) {
            return plainKey;
        }
        String saltB64 = plainPrefs.get(SALT_KEY, null);
        byte[] salt;
        if (saltB64 == null) {
            salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            plainPrefs.put(SALT_KEY, Base64.getEncoder().encodeToString(salt));
        } else {
            salt = Base64.getDecoder().decode(saltB64);
        }
        char[] material = (System.getProperty("user.name", "cn1")
                // "\0", not a literal zero byte in the file. Java accepts the raw
                // character, but git then classifies the whole source as binary: diffs
                // report "- -" instead of lines, and grep stops matching it, so every
                // later review of this file is blind. The octal escape rather than
                // \u0000 because unicode escapes are processed before the source is
                // tokenized, which is a footgun this line does not need to inherit.
                + "\0" + System.getProperty("user.home", "")).toCharArray();
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] derived = f.generateSecret(
                new PBEKeySpec(material, salt, PBKDF2_ROUNDS, 256)).getEncoded();
        plainKey = new SecretKeySpec(derived, "AES");
        return plainKey;
    }
}
