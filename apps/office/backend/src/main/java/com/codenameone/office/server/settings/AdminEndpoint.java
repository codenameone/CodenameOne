/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codenameone.office.server.settings;

import com.codename1.appkit.server.Caller;
import com.codename1.appkit.server.Grants;
import com.codename1.backend.DataSource;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.SecuritySchema;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import com.codename1.backend.security.core.userdetails.UserDetails;
import com.codenameone.office.api.AdminApiServer;
import com.codenameone.office.api.AdminUserDto;
import com.codenameone.office.api.ServerHealthDto;
import com.codenameone.office.api.StorageAccountDto;
import com.codenameone.office.api.StorageDefaultsDto;
import com.codenameone.office.api.StorageUsageDto;
import com.codenameone.office.api.UserUsageDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import com.codenameone.office.server.quota.StorageAccount;
import com.codenameone.office.server.quota.StoragePlans;
import com.codenameone.office.server.relay.RelayHub;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// `/api/admin`: the figures the Administration dashboard draws -- the server's health,
/// the storage each owner uses -- and the account list an administrator searches,
/// disables and promotes from. Every call needs [Accounts#ADMIN].
///
/// Storage is measured from what the database holds for each document (its content, its
/// operation log and its snapshot, in characters), which is what a document costs the
/// server; session blobs have their own per-document quota and are not counted here.
@Component
public class AdminEndpoint implements AdminApiServer {
    /// The most accounts one search answers with.
    static final int MAX_USERS = 500;

    private final DataSource db;
    private final JdbcUserDetailsManager users;
    private final Grants grants;
    private final OfficeDocumentRepository documents;
    private final RelayHub relay;
    private final Documents store;
    private final StoragePlans plans;
    private final String version;
    private final long started = System.currentTimeMillis();

    public AdminEndpoint(DataSource db, JdbcUserDetailsManager users, Grants grants,
            OfficeDocumentRepository documents, RelayHub relay, Documents store, StoragePlans plans,
            @Value("${office.version:development}") String version) {
        this.db = db;
        this.users = users;
        this.grants = grants;
        this.documents = documents;
        this.relay = relay;
        this.store = store;
        this.plans = plans;
        this.version = version;
    }

    @Override
    public ServerHealthDto health() throws Exception {
        admin();
        boolean ok;
        List<Account> all = Collections.emptyList();
        try {
            all = accounts();
            ok = true;
        } catch (IOException err) {
            ok = false;
        }
        int admins = 0;
        int disabled = 0;
        for (Account a : all) {
            admins += a.admin ? 1 : 0;
            disabled += a.enabled ? 0 : 1;
        }
        int docs = ok ? live().size() : 0;
        return new ServerHealthDto(version, (System.currentTimeMillis() - started) / 1000L,
                db.dialect().getName(), ok, db.getOpenCount(), db.getMaxSize(), db.getPendingCount(),
                relay.connections(), all.size(), admins, disabled, docs);
    }

    @Override
    public StorageUsageDto storage() throws Exception {
        admin();
        Map<String, long[]> per = usage();
        long total = 0;
        int count = 0;
        List<UserUsageDto> out = new ArrayList<>();
        for (Map.Entry<String, long[]> e : per.entrySet()) {
            total += e.getValue()[1];
            count += (int) e.getValue()[0];
            out.add(new UserUsageDto(e.getKey(), (int) e.getValue()[0], e.getValue()[1]));
        }
        out.sort((a, b) -> a.bytes() == b.bytes() ? a.name().compareTo(b.name())
                : Long.compare(b.bytes(), a.bytes()));
        store.ensureCounted();
        return new StorageUsageDto(total, count, out, storageAccounts(), plans.freeQuota());
    }

    @Override
    public List<StorageAccountDto> storageAccounts() throws Exception {
        admin();
        List<StorageAccountDto> out = new ArrayList<>();
        for (StorageAccount a : plans.accounts()) {
            out.add(dto(a));
        }
        out.sort((a, b) -> a.id().compareTo(b.id()));
        return out;
    }

    private StorageAccountDto dto(StorageAccount a) throws IOException {
        return new StorageAccountDto(a.getId(), a.getOwnerKind(), a.getOwnerId(), plans.nameOf(a), a.getPlan(),
                a.getQuotaBytes(), a.getPaidUntil(), a.getBackend(), plans.used(a.getId()));
    }

    @Override
    public StorageAccountDto grantStorage(StorageAccountDto in) throws Exception {
        admin();
        if (in == null) {
            throw new ResponseStatusException(400, "Send the account to grant");
        }
        StorageAccount a = plans.grant(Caller.name(), in.ownerKind(), in.ownerId(), in.quotaBytes(),
                in.paidUntil(), in.plan());
        // documents already charged to another payer move to this one
        store.recountStorage();
        return dto(a);
    }

    @Override
    public List<StorageAccountDto> revokeStorage(StorageAccountDto in) throws Exception {
        admin();
        if (in == null) {
            throw new ResponseStatusException(400, "Send the account to revoke");
        }
        plans.revoke(Caller.name(), in.ownerKind(), in.ownerId());
        store.recountStorage();
        return storageAccounts();
    }

    @Override
    public StorageDefaultsDto storageDefaults(StorageDefaultsDto in) throws Exception {
        admin();
        if (in == null) {
            throw new ResponseStatusException(400, "Send the defaults");
        }
        plans.setFreeQuota(Caller.name(), in.freeQuotaBytes());
        return new StorageDefaultsDto(plans.freeQuota());
    }

    @Override
    public StorageUsageDto recountStorage() throws Exception {
        admin();
        store.recountStorage();
        return storage();
    }

    @Override
    public List<AdminUserDto> users(String q) throws Exception {
        admin();
        String needle = Accounts.email(q);
        Map<String, long[]> per = usage();
        List<AdminUserDto> out = new ArrayList<>();
        for (Account a : accounts()) {
            if (needle.length() > 0 && a.name.indexOf(needle) < 0) {
                continue;
            }
            out.add(dto(a, per));
            if (out.size() >= MAX_USERS) {
                break;
            }
        }
        return out;
    }

    @Override
    public AdminUserDto update(AdminUserDto in) throws Exception {
        admin();
        String name = in == null ? "" : Accounts.email(in.name());
        if (name.equals(Accounts.email(Caller.name())) && (!in.enabled() || !in.admin())) {
            // Locking yourself out is never what was meant, and on a server with one
            // administrator it cannot be undone from the app.
            throw new ResponseStatusException(409, "You cannot disable your own account or remove your own "
                    + "administrator role; ask another administrator");
        }
        if (name.isEmpty() || !users.userExists(name)) {
            throw new ResponseStatusException(404, "No account is called " + name);
        }
        UserDetails existing = users.loadUserByUsername(name);
        User.UserBuilder b = User.withUsername(existing.getUsername()).password(existing.getPassword())
                .disabled(!in.enabled());
        b.roles(Accounts.rolesOf(existing, in.admin()));
        users.updateUser(b.build());
        if (!in.enabled() || !in.admin()) {
            // Tokens carry the roles they were issued with; ending them makes the change
            // apply now rather than when the tokens expire.
            grants.endAll(name);
        }
        for (Account a : accounts()) {
            if (a.name.equals(name)) {
                return dto(a, usage());
            }
        }
        throw new ResponseStatusException(404, "No account is called " + name);
    }

    private static AdminUserDto dto(Account a, Map<String, long[]> per) {
        long[] u = per.get(a.name);
        return new AdminUserDto(a.name, a.enabled, a.admin, u == null ? 0 : (int) u[0], u == null ? 0 : u[1]);
    }

    /// Live (not trashed) documents.
    private List<OfficeDocument> live() {
        List<OfficeDocument> out = new ArrayList<>();
        for (OfficeDocument d : documents.findAll()) {
            if (d.getTrashedAt().toEpochMilli() == 0L) {
                out.add(d);
            }
        }
        return out;
    }

    /// Per owner: {documents, characters}. Trashed documents still take space, so count them.
    private Map<String, long[]> usage() {
        Map<String, long[]> per = new HashMap<>();
        for (OfficeDocument d : documents.findAll()) {
            long[] u = per.computeIfAbsent(d.getOwner(), k -> new long[2]);
            u[0]++;
            // what the quotas count, so the two views agree: a stub's declared length
            u[1] += Documents.storedSize(d) + len(d.getTitle());
        }
        return per;
    }

    private static long len(String s) {
        return s == null ? 0 : s.length();
    }

    /// Every account, by name, read from the runtime's own user tables.
    private List<Account> accounts() throws IOException {
        Set<String> admins = new HashSet<>();
        for (Object o : db.query("SELECT username_key, authority FROM " + SecuritySchema.table("cn1_authorities"),
                null)) {
            Map row = (Map) o;
            if (("ROLE_" + Accounts.ADMIN).equals(String.valueOf(row.get("authority")))) {
                admins.add(String.valueOf(row.get("username_key")));
            }
        }
        List<Account> out = new ArrayList<>();
        for (Object o : db.query("SELECT username, username_key, enabled FROM " + SecuritySchema.table("cn1_users")
                + " ORDER BY username", null)) {
            Map row = (Map) o;
            String name = String.valueOf(row.get("username"));
            out.add(new Account(name, truth(row.get("enabled")),
                    admins.contains(String.valueOf(row.get("username_key")))));
        }
        return out;
    }

    private static boolean truth(Object v) {
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue() != 0;
        }
        return v != null && ("true".equalsIgnoreCase(v.toString()) || "1".equals(v.toString()));
    }

    private static void admin() {
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can do that");
        }
    }

    private static final class Account {
        final String name;
        final boolean enabled;
        final boolean admin;

        Account(String name, boolean enabled, boolean admin) {
            this.name = name;
            this.enabled = enabled;
            this.admin = admin;
        }
    }
}
