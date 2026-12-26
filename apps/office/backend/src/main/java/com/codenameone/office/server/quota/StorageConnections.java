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
package com.codenameone.office.server.quota;

import com.codename1.backend.HttpProxy;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.PostConstruct;
import com.codename1.backend.annotations.Scheduled;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.aws.Credentials;
import com.codename1.backend.aws.S3;
import com.codename1.backend.security.oauth2.client.credentials.GoogleServiceAccountCredentials;
import com.codename1.backend.storage.ObjectStorage;
import com.codename1.backend.storage.azure.AzureBlobStorage;
import com.codename1.backend.storage.gcs.GcsStorage;
import com.codenameone.office.api.StorageBackendDto;
import com.codenameone.office.api.StorageConnectDto;
import com.codenameone.office.api.StorageConnectResultDto;
import com.codenameone.office.api.StorageFieldDto;
import com.codenameone.office.api.StorageFieldValueDto;
import com.codenameone.office.api.StorageMigrationDto;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.scim.GroupDirectory;
import com.codenameone.office.server.scim.MembershipListener;
import com.codenameone.office.server.storage.OfficeStorage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/// Buckets of an account's own: connecting one, opening it, and moving the
/// account's documents into it and back out.
///
/// The owner of an account connects it -- the user for their own, a group's lead,
/// an administrator for the organization ([StoragePlans#canUpgrade]). Connecting
/// verifies the credentials, creates the bucket when it is missing, probes it with
/// a put, get, list and delete, and only then stores the credentials, sealed with
/// `office.storage.secret-key` ([StorageCrypto]). The account becomes unlimited
/// (`quotaBytes` -1): its owner pays the provider directly. New content of the
/// account goes to the bucket at once ([StoragePlans#storeTail]); what it had is
/// moved in the background, one document at a time ([Documents#relocate]), from a
/// [StorageMigration] row a restart resumes. Disconnecting moves it back.
///
/// No CORS rule is set on the bucket: the clients reach content through this
/// server, never the bucket directly.
///
/// Credentials never leave: no DTO, audit entry or log line carries them.
@Component
public class StorageConnections implements StorageBackendOpener, MembershipListener {
    /// The plan label of an account with a bucket of its own.
    public static final String OWN_PLAN = "Own storage";
    private static final String PROBE = "quantum-office-probe/";

    /// Opens an object store from a provider kind, endpoint, region and the
    /// credential fields; tests put a fake here.
    public interface StoreFactory {
        /// The store.
        ///
        /// #### Parameters
        ///
        /// - `kind`: `s3`, `azure` or `gcs`
        /// - `endpoint`: the endpoint, "" for the provider's own
        /// - `region`: the region
        /// - `credential`: the credential fields by name
        ///
        /// #### Returns
        ///
        /// the store
        ObjectStorage open(String kind, String endpoint, String region, Map<String, String> credential)
                throws IOException;
    }

    private final StoragePlans plans;
    private final StorageAccountRepository accounts;
    private final StorageMigrationRepository migrations;
    private final Documents documents;
    private final Policies policies;
    private final GroupDirectory directory;
    private final StorageCrypto crypto;
    private final boolean auto;
    private final AtomicReference<Cloudflare> cloudflare = new AtomicReference<Cloudflare>();
    private final AtomicReference<StoreFactory> factory = new AtomicReference<StoreFactory>();
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final SecureRandom random = new SecureRandom();
    // whether a typed endpoint may name this machine or a private network
    private final boolean privateEndpoints;

    /// The service; see [#register].
    public StorageConnections(StoragePlans plans, StorageAccountRepository accounts,
            StorageMigrationRepository migrations, Documents documents, GroupDirectory directory, Policies policies,
            @Value("${office.storage.secret-key:}") String secretKey,
            @Value("${office.cloudflare.api:https://api.cloudflare.com/client/v4}") String cloudflareApi,
            @Value("${office.storage.migrate.auto:true}") String auto,
            @Value("${office.storage.private-endpoints:false}") String privateEndpoints) {
        this.plans = plans;
        this.accounts = accounts;
        this.migrations = migrations;
        this.documents = documents;
        this.policies = policies;
        this.crypto = new StorageCrypto(secretKey);
        this.auto = !"false".equalsIgnoreCase(auto == null ? "" : auto.trim());
        this.privateEndpoints = "true".equalsIgnoreCase(privateEndpoints == null ? "" : privateEndpoints.trim());
        this.cloudflare.set(new Cloudflare(cloudflareApi));
        this.factory.set(StorageConnections::openStore);
        this.directory = directory;
    }

    /// Registers this as the opener of accounts' buckets and as the listener of
    /// group membership changes, once the service is built.
    @PostConstruct
    public void register() {
        plans.setBackendOpener(this);
        directory.setMembershipListener(this);
    }

    /// Points the Cloudflare API somewhere else; for tests.
    public void setCloudflareApi(String api) {
        cloudflare.set(new Cloudflare(api));
    }

    /// Replaces what opens stores; for tests. Null restores the real one.
    public void setStoreFactory(StoreFactory f) {
        factory.set(f == null ? StorageConnections::openStore : f);
        plans.forgetStores();
    }

    private static ObjectStorage openStore(String kind, String endpoint, String region, Map<String, String> c)
            throws IOException {
        if (StorageProviders.AZURE.equals(kind)) {
            AzureBlobStorage s = AzureBlobStorage.forAccountKey(c.get("accountName"), c.get("accountKey"));
            return endpoint.isEmpty() ? s : s.withEndpoint(endpoint);
        }
        if (StorageProviders.GCS.equals(kind)) {
            String project = c.get("project");
            return GcsStorage.forCredentials(GoogleServiceAccountCredentials.fromJson(c.get("serviceAccountJson")),
                    project == null || project.isEmpty() ? null : project);
        }
        return S3.forEndpoint(new Credentials(c.get("accessKey"), c.get("secretKey"), null), region, endpoint);
    }

    @Override
    public OfficeStorage open(StorageAccount account) throws IOException {
        StorageProviders.Provider p = StorageProviders.find(account.getProvider());
        String kind = p == null ? StorageProviders.S3 : p.kind;
        Map<String, String> c = StorageCrypto.decode(crypto.open(account.getCredential()));
        try {
            // again at every open, not only at connect: a name that resolved to the internet
            // then may resolve elsewhere now, and a connection saved while private
            // endpoints were allowed stays saved after they are not
            if (!account.getEndpoint().isEmpty()) {
                checkTyped(account.getEndpoint());
            }
            checkReach(kind, c);
        } catch (ConnectFailure refused) {
            throw new IOException(refused.getMessage(), refused);
        }
        return OfficeStorage.over(factory.get().open(kind, account.getEndpoint(), account.getRegion(), c),
                account.getBucket());
    }

    @Override
    public StorageAccount source(String accountId, String tag) {
        StorageMigration m = migrations.findById(accountId);
        if (m == null || !tag.equals(m.getSourceTag()) || m.getSourceCredential().isEmpty()) {
            return null;
        }
        StorageAccount a = new StorageAccount();
        a.setId(accountId);
        a.setBackend(m.getSourceProvider());
        a.setProvider(m.getSourceProvider());
        a.setEndpoint(m.getSourceEndpoint());
        a.setRegion(m.getSourceRegion());
        a.setBucket(m.getSourceBucket());
        a.setCredential(m.getSourceCredential());
        return a;
    }

    @Override
    public void membershipChanged(String username) {
        try {
            documents.rechargeOwner(username);
        } catch (IOException | RuntimeException failed) { //NOPMD AvoidCatchingGenericException - a membership write must not fail over accounting; the hourly recount settles the charge
            // left to the hourly recount
        }
    }

    /// The account `ownerKind`/`ownerId` names, for `caller`, who must own it.
    private Payer target(String caller, String ownerKind, String ownerId) throws IOException {
        String kind = ownerKind == null || ownerKind.trim().isEmpty() ? StorageAccount.USER : ownerKind.trim();
        String id;
        if (StorageAccount.USER.equalsIgnoreCase(kind)) {
            kind = StorageAccount.USER;
            id = ownerId == null || ownerId.trim().isEmpty() ? caller : ownerId.trim();
        } else if (StorageAccount.GROUP.equalsIgnoreCase(kind)) {
            kind = StorageAccount.GROUP;
            id = ownerId == null ? "" : ownerId.trim();
        } else if (StorageAccount.ORG.equalsIgnoreCase(kind)) {
            kind = StorageAccount.ORG;
            id = "";
        } else {
            throw new ResponseStatusException(400, "An account is held by a user, a group or the org");
        }
        String key = StorageAccount.key(kind, id);
        Payer p = new Payer(key, kind, id, id, "", -1L, 0L, "");
        if (!plans.canUpgrade(p, caller)) {
            throw new ResponseStatusException(403, "Only the account's owner may change where its documents live");
        }
        return p;
    }

    private static StorageConnectResultDto fail(ConnectFailure f) {
        return new StorageConnectResultDto(false, f.step, f.code, f.getMessage(), f.hint, null);
    }

    /// Connects a bucket; see the class comment. Every failure is a guided answer.
    public StorageConnectResultDto connect(String caller, StorageConnectDto in) throws IOException {
        if (in == null) {
            throw new ResponseStatusException(400, "Send the provider and its fields");
        }
        Payer t = target(caller, in.ownerKind(), in.ownerId());
        try {
            return connected(caller, t, in);
        } catch (ConnectFailure f) {
            return fail(f);
        }
    }

    private StorageConnectResultDto connected(String caller, Payer t, StorageConnectDto in)
            throws IOException, ConnectFailure {
        if (!crypto.ready()) {
            throw new ConnectFailure("config", "no-server-key", "This server cannot store bucket credentials yet.",
                    "An administrator sets office.storage.secret-key (a long random secret) in the server's "
                            + "configuration and restarts it; then connect again.");
        }
        StorageProviders.Provider p = StorageProviders.find(in.provider());
        if (p == null) {
            throw new ConnectFailure("input", "unknown-provider", "That storage provider is not offered.",
                    "Choose one from the list.");
        }
        Map<String, String> f = values(p, in.fields());
        StorageMigration m = migrations.findById(t.getKey());
        if (m != null && m.isMoving()) {
            throw new ConnectFailure("move", "migration-running", "This account's documents are still being moved.",
                    "Wait until the move finishes, then connect again.");
        }
        Map<String, String> credential = new LinkedHashMap<String, String>();
        String endpoint;
        String region;
        String account = f.containsKey("accountId") ? f.get("accountId") : "";
        if (StorageProviders.R2.equals(p.id)) {
            if (!account.isEmpty() && !hostLabel(account)) {
                throw new ConnectFailure("input", "bad-account-id", "That is not a Cloudflare account ID.",
                        "Copy the 32-character ID from the dashboard URL of the account.");
            }
            String[] keys = cloudflare.get().derive(f.get("token"), account);
            if (!hostLabel(keys[2])) {
                throw new ConnectFailure("bucket", "bad-account-id", "Cloudflare answered with an account ID "
                        + "this server cannot use.", "Paste the account ID from the dashboard URL.");
            }
            credential.put("accessKey", keys[0]);
            credential.put("secretKey", keys[1]);
            endpoint = p.endpoint("", keys[2]);
            region = p.region;
        } else if (StorageProviders.AZURE.equals(p.kind) || StorageProviders.GCS.equals(p.kind)) {
            for (StorageFieldDto d : p.fields) {
                if (!"bucket".equals(d.name()) && !"endpoint".equals(d.name()) && f.containsKey(d.name())) {
                    credential.put(d.name(), f.get(d.name()));
                }
            }
            endpoint = f.containsKey("endpoint") ? f.get("endpoint") : "";
            region = "";
            if (!endpoint.isEmpty()) {
                checkTyped(endpoint);
            }
        } else {
            credential.put("accessKey", f.get("accessKey"));
            credential.put("secretKey", f.get("secretKey"));
            region = f.containsKey("region") ? f.get("region") : "us-east-1";
            if (!hostLabel(region)) {
                throw new ConnectFailure("input", "bad-region", "That is not a region name.",
                        "Use the region's code, such as us-east-1: letters, digits and hyphens.");
            }
            if (p.endpointTemplate.isEmpty()) {
                endpoint = f.get("endpoint");
                checkTyped(endpoint);
            } else {
                endpoint = p.endpoint(region, "");
            }
        }
        String bucket = f.containsKey("bucket") ? f.get("bucket") : "quantum-office-" + shortId();
        boolean pasted = !account.isEmpty();
        checkReach(p.kind, credential);
        ObjectStorage store;
        try {
            store = factory.get().open(p.kind, endpoint, region, credential);
            store.createBucket(bucket);
        } catch (IOException | RuntimeException failed) {
            throw ConnectFailure.classify("bucket", failed, p.id, pasted);
        }
        probe(store, bucket, p.id, pasted);
        StorageAccount a = save(t, p.id, endpoint, region, bucket, crypto.seal(StorageCrypto.encode(credential)), m);
        policies.record(caller, "storage-connect", t.getKey(), p.id + " " + bucket);
        documents.recountStorage();
        return new StorageConnectResultDto(true, "", "", "Connected", "", backend(a));
    }

    /// Whether `v` can stand in a host name where a provider's endpoint template puts it: 1 to
    /// 63 lower-case letters, digits and hyphens. A region or account ID is spliced into the
    /// host, and `evil.example/` would have moved the request to a host of the user's choosing.
    static boolean hostLabel(String v) {
        int n = v == null ? 0 : v.length();
        if (n == 0 || n > 63) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            char c = v.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    /// Refuses a typed endpoint that is not http(s), or that names this machine or a private
    /// network: the server connects to it and echoes what answers, so it would otherwise be a
    /// way to reach the cloud's metadata service or the server's own neighbours. A self-hosted
    /// server whose bucket is on its LAN sets `office.storage.private-endpoints=true`.
    private void checkTyped(String endpoint) throws ConnectFailure {
        String host = host(endpoint);
        if (host == null) {
            throw new ConnectFailure("input", "bad-endpoint", "That is not an endpoint address.",
                    "Enter the service's address, starting with https://.");
        }
        if (!privateEndpoints && HttpProxy.isInternalHost(host)) {
            throw new ConnectFailure("input", "private-endpoint", "That address is on a private network.",
                    "This server only connects to storage on the internet. An administrator who keeps the "
                            + "bucket on the server's own network sets office.storage.private-endpoints=true.");
        }
    }

    /// Refuses a Google service account whose `token_uri` the server could not be let reach:
    /// it is pasted with the key, and connecting posts a signed request to it.
    private void checkReach(String kind, Map<String, String> credential) throws ConnectFailure {
        if (!StorageProviders.GCS.equals(kind)) {
            return;
        }
        String json = credential.get("serviceAccountJson");
        Object uri = null;
        if (json != null) {
            try {
                uri = com.codename1.backend.Json.parseObject(json).get("token_uri");
            } catch (IOException | RuntimeException unreadable) {
                // reported by the credentials parser, which reads the same text next
                return;
            }
        }
        if (uri instanceof String && ((String) uri).length() > 0) {
            String u = (String) uri;
            if (!u.regionMatches(true, 0, "https://", 0, 8)) {
                throw new ConnectFailure("input", "bad-endpoint", "The service account's token address is not "
                        + "https.", "Download the key file from the Google Cloud console again and paste it as it is.");
            }
            checkTyped(u);
        }
    }

    /// The host of an `http://` or `https://` endpoint, without port or brackets' content
    /// changed, or null when it is neither.
    static String host(String endpoint) {
        String e = endpoint == null ? "" : endpoint.trim();
        int start;
        if (e.regionMatches(true, 0, "https://", 0, 8)) {
            start = 8;
        } else if (e.regionMatches(true, 0, "http://", 0, 7)) {
            start = 7;
        } else {
            return null;
        }
        int end = e.length();
        for (int i = start; i < e.length(); i++) {
            char c = e.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String hostPort = e.substring(start, end);
        if (hostPort.indexOf('@') >= 0) {
            // credentials in the authority are never what a bucket endpoint needs, and they
            // hide the real host from a reader
            return null;
        }
        String host;
        if (hostPort.startsWith("[")) {
            int close = hostPort.indexOf(']');
            host = close < 0 ? null : hostPort.substring(0, close + 1);
        } else {
            int colon = hostPort.indexOf(':');
            host = colon < 0 ? hostPort : hostPort.substring(0, colon);
        }
        return host == null || host.isEmpty() ? null : host;
    }

    private Map<String, String> values(StorageProviders.Provider p, List<StorageFieldValueDto> given)
            throws ConnectFailure {
        Map<String, String> f = new LinkedHashMap<String, String>();
        if (given != null) {
            for (StorageFieldValueDto v : given) {
                if (v != null && v.name() != null && v.value() != null && !v.value().trim().isEmpty()) {
                    f.put(v.name(), "serviceAccountJson".equals(v.name()) ? v.value() : v.value().trim());
                }
            }
        }
        for (StorageFieldDto d : p.fields) {
            if (d.required() && !f.containsKey(d.name())) {
                throw new ConnectFailure("input", "missing-field", "Fill in " + d.label() + ".",
                        d.help().isEmpty() ? "It is needed to reach the bucket." : d.help());
            }
        }
        if (StorageProviders.S3.equals(p.kind) && f.containsKey("bucket") && !bucketName(f.get("bucket"))) {
            throw new ConnectFailure("input", "bad-bucket-name", "That is not a valid bucket name.",
                    "Use 3 to 63 lower-case letters, digits, dots and hyphens, or leave it empty.");
        }
        return f;
    }

    /// Whether `b` is a valid S3 bucket name: 3 to 63 lower-case letters, digits, dots
    /// and hyphens, starting and ending with a letter or digit. A loop, not a regular
    /// expression: the native build's String has none.
    private static boolean bucketName(String b) {
        int n = b.length();
        if (n < 3 || n > 63) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            char c = b.charAt(i);
            boolean alnum = c >= 'a' && c <= 'z' || c >= '0' && c <= '9';
            if (!alnum && ((c != '.' && c != '-') || i == 0 || i == n - 1)) {
                return false;
            }
        }
        return true;
    }

    private String shortId() {
        byte[] b = new byte[4];
        random.nextBytes(b);
        return Cloudflare.hex(b);
    }

    /// Writes, reads back, lists and deletes a small object: what the account's
    /// content will need, proven before anything is stored.
    private static void probe(ObjectStorage store, String bucket, String provider, boolean pasted)
            throws ConnectFailure {
        String key = PROBE + Long.toHexString(System.nanoTime());
        byte[] body = ("quantum office probe " + key).getBytes(StandardCharsets.UTF_8);
        try {
            store.putObject(bucket, key, body, "application/octet-stream");
            byte[] back = store.getObject(bucket, key);
            List<String> listed = store.listObjects(bucket, PROBE, 1000);
            store.deleteObject(bucket, key);
            if (!Arrays.equals(body, back) || !listed.contains(key)) {
                throw new ConnectFailure("probe", "probe-mismatch", "The bucket did not give back what was stored.",
                        "Check that the endpoint is the provider's S3 address and that nothing rewrites objects.");
            }
        } catch (IOException | RuntimeException failed) {
            throw ConnectFailure.classify("probe", failed, provider, pasted);
        }
    }

    private StorageAccount save(Payer t, String provider, String endpoint, String region, String bucket,
            String sealed, StorageMigration was) {
        StorageAccount a = accounts.findById(t.getKey());
        boolean fresh = a == null;
        StorageMigration m = was;
        if (m == null) {
            m = new StorageMigration();
            m.setId(t.getKey());
        }
        boolean hosted = fresh || StorageAccount.HOSTED.equals(a.getBackend());
        if (hosted) {
            m.setCreated(fresh ? 1 : 0);
            m.setPriorQuota(fresh ? 0L : a.getQuotaBytes());
            m.setPriorPlan(fresh ? "" : a.getPlan());
            m.setPriorPaidUntil(fresh ? 0L : a.getPaidUntil());
            source(m, null);
        } else if (StoragePlans.tag(provider, endpoint, region, bucket).equals(StoragePlans.tagOf(a))) {
            source(m, null);
        } else {
            source(m, a);
        }
        if (fresh) {
            a = new StorageAccount();
            a.setId(t.getKey());
            a.setOwnerKind(t.getKind());
            a.setOwnerId(t.getOwnerId());
        }
        a.setBackend(provider);
        a.setProvider(provider);
        a.setEndpoint(endpoint);
        a.setRegion(region);
        a.setBucket(bucket);
        a.setCredential(sealed);
        a.setQuotaBytes(-1L);
        a.setPlan(OWN_PLAN);
        a.setPaidUntil(0L);
        a.setUpdatedAt(System.currentTimeMillis());
        if (fresh) {
            accounts.insert(a);
        } else {
            accounts.save(a);
        }
        start(m, was == null);
        plans.forgetStores();
        return a;
    }

    private static void source(StorageMigration m, StorageAccount from) {
        m.setSourceProvider(from == null ? "" : from.getProvider());
        m.setSourceEndpoint(from == null ? "" : from.getEndpoint());
        m.setSourceRegion(from == null ? "" : from.getRegion());
        m.setSourceBucket(from == null ? "" : from.getBucket());
        m.setSourceCredential(from == null ? "" : from.getCredential());
        m.setSourceTag(from == null ? "" : StoragePlans.tagOf(from));
    }

    private void start(StorageMigration m, boolean fresh) {
        m.setState(StorageMigration.RUNNING);
        m.setDone(0L);
        m.setTotal(0L);
        m.setFailed(0L);
        m.setLastError("");
        m.setUpdatedAt(System.currentTimeMillis());
        if (fresh) {
            migrations.insert(m);
        } else {
            migrations.save(m);
        }
    }

    /// Moves the account's documents back to the server's own store, then forgets
    /// the bucket. Refused with the guided 413 when they would not fit the quota the
    /// account goes back to.
    public StorageConnectResultDto disconnect(String caller, String ownerKind, String ownerId) throws IOException {
        Payer t = target(caller, ownerKind, ownerId);
        StorageAccount a = accounts.findById(t.getKey());
        if (a == null || StorageAccount.HOSTED.equals(a.getBackend())) {
            return fail(new ConnectFailure("input", "not-connected", "This account has no bucket of its own.",
                    "Its documents are already in the server's storage."));
        }
        StorageMigration m = migrations.findById(t.getKey());
        if (m != null && m.isMoving()) {
            return fail(new ConnectFailure("move", "migration-running",
                    "This account's documents are still being moved.", "Wait until the move finishes."));
        }
        boolean created = m == null || m.getCreated() == 1;
        long quota = created ? (StorageAccount.USER.equals(t.getKind()) ? plans.freeQuota() : -1L)
                : m.getPriorQuota();
        long used = plans.used(t.getKey());
        if (quota >= 0 && used > quota) {
            Payer back = new Payer(t.getKey(), t.getKind(), t.getOwnerId(), plans.nameOf(a),
                    created ? "free" : m.getPriorPlan(), quota, 0L, StorageAccount.HOSTED);
            throw new QuotaExceededException(back, 0L, used, true);
        }
        if (created && !StorageAccount.USER.equals(t.getKind())) {
            // the account is removed, and its members fall back to payers of their own
            plans.checkFallback(t.getKey(), documents.owners(), caller);
        }
        boolean fresh = m == null;
        if (fresh) {
            m = new StorageMigration();
            m.setId(t.getKey());
            m.setCreated(1);
        }
        source(m, a);
        if (created) {
            accounts.deleteById(a.getId());
        } else {
            a.setBackend(StorageAccount.HOSTED);
            a.setProvider("");
            a.setEndpoint("");
            a.setRegion("");
            a.setBucket("");
            a.setCredential("");
            a.setQuotaBytes(m.getPriorQuota());
            a.setPlan(m.getPriorPlan());
            a.setPaidUntil(m.getPriorPaidUntil());
            a.setUpdatedAt(System.currentTimeMillis());
            accounts.save(a);
        }
        start(m, fresh);
        plans.forgetStores();
        policies.record(caller, "storage-disconnect", t.getKey(), m.getSourceProvider() + " " + m.getSourceBucket());
        documents.recountStorage();
        return new StorageConnectResultDto(true, "", "", "Moving back to the server's storage", "",
                new StorageBackendDto(StorageAccount.HOSTED, "", "", "", ""));
    }

    /// Where `a`'s documents live, without a secret.
    static StorageBackendDto backend(StorageAccount a) {
        if (a == null || StorageAccount.HOSTED.equals(a.getBackend())) {
            return new StorageBackendDto(StorageAccount.HOSTED, "", "", "", "");
        }
        StorageProviders.Provider p = StorageProviders.find(a.getProvider());
        String host = a.getEndpoint();
        int scheme = host.indexOf("://");
        if (scheme >= 0) {
            host = host.substring(scheme + 3);
        }
        int slash = host.indexOf('/');
        if (slash >= 0) {
            host = host.substring(0, slash);
        }
        if (host.isEmpty() && p != null && StorageProviders.AZURE.equals(p.kind)) {
            host = p.endpoint("", "").replace("https://", "");
        }
        return new StorageBackendDto("own", a.getProvider(), p == null ? a.getProvider() : p.name, a.getBucket(),
                host);
    }

    /// Where the documents of `caller`'s paying account live.
    public StorageBackendDto backendOf(String caller) throws IOException {
        return backend(accounts.findById(plans.resolve(caller).getKey()));
    }

    /// The move of `caller`'s paying account's documents.
    ///
    /// After a user's own account disconnected and was removed, they are paid for by
    /// another account, so their own account's move is looked up as well.
    public StorageMigrationDto migrationOf(String caller) throws IOException {
        StorageMigration m = migrations.findById(plans.resolve(caller).getKey());
        if (m == null) {
            m = migrations.findById(StorageAccount.key(StorageAccount.USER, caller));
        }
        if (m == null) {
            return new StorageMigrationDto(StorageMigration.NONE, 0L, 0L, 0L, "");
        }
        return new StorageMigrationDto(m.getState(), m.getDone(), m.getTotal(), m.getFailed(), m.getLastError());
    }

    /// Runs every move that is under way: a connect or disconnect starts one by
    /// writing its row, and this picks it up within seconds, after that request's
    /// transaction committed. The same pass resumes a move a restart interrupted, and
    /// retries documents an earlier pass left behind. Off with
    /// `office.storage.migrate.auto=false`, where tests run [#runMigration] themselves.
    @Scheduled(fixedDelay = 20000, initialDelay = 20000)
    public void tick() throws IOException {
        if (auto) {
            resume();
        }
    }

    /// One pass over every move under way, now.
    public void resume() throws IOException {
        for (StorageMigration m : migrations.findAll()) {
            if (m.isMoving()) {
                runMigration(m.getId());
            }
        }
    }

    /// One pass of account `key`'s move: every document it concerns, each copied and
    /// swapped on its own ([Documents#relocate]). The earlier bucket's credential is
    /// forgotten only when none is left behind. One pass per account at a time.
    public void runMigration(String key) throws IOException {
        if (!running.add(key)) {
            return;
        }
        try {
            StorageMigration m = migrations.findById(key);
            if (m == null || !m.isMoving()) {
                return;
            }
            List<String> ids = documents.concerning(key);
            long done = 0;
            long failed = 0;
            String last = "";
            m.setTotal(ids.size());
            for (String id : ids) {
                try {
                    if (documents.relocate(id)) {
                        done++;
                    } else {
                        failed++;
                        last = "A document kept changing while it was moved; it is retried";
                    }
                } catch (IOException | RuntimeException moveFailed) { //NOPMD AvoidCatchingGenericException - one document's failure must not stop the others
                    failed++;
                    last = ConnectFailure.classify("move", moveFailed, m.getSourceProvider(), false).getMessage();
                }
                m.setDone(done);
                m.setFailed(failed);
                m.setLastError(last.length() > 255 ? last.substring(0, 255) : last);
                m.setUpdatedAt(System.currentTimeMillis());
                migrations.save(m);
            }
            m.setState(failed == 0 ? StorageMigration.DONE : StorageMigration.FAILED);
            if (failed == 0) {
                source(m, null);
            }
            m.setUpdatedAt(System.currentTimeMillis());
            migrations.save(m);
            plans.forgetStores();
        } finally {
            running.remove(key);
        }
    }
}
