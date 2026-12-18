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
package com.codenameone.office.server.workflow;

import com.codename1.backend.Base64;
import com.codename1.backend.Crypto;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.settings.ServerSettings;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Submission to an LTI 1.3 platform: a verified launch is remembered per user and target,
/// and a later Submit turns it into an Assignment and Grade Services score
/// (`activityProgress` Submitted, `gradingProgress` PendingManual) for the launched user on
/// the launched line item, through a token from the platform's token endpoint.
///
/// Platforms are configured by issuer in `office.lti.platforms`: entries separated by `;`,
/// each `issuer|clientId|tokenUrl|jwksUrl`.
///
/// The file itself does not travel in a score; AGS has no field for it. A deep-linking
/// launch instead gets the file back as a content item whose URL is a signed, time-limited
/// link served by [LtiFileEndpoint] without sign-in.
@Component
public class LtiSubmissions {
    /// Makes the tool that signs as a client id.
    public interface ToolFactory {
        /// The tool for `clientId`, or null when no tool key is configured.
        LtiTool tool(String clientId) throws IOException;
    }

    /// One platform's registration.
    public static final class Platform {
        private final String issuer;
        private final String clientId;
        private final String tokenUrl;
        private final String jwksUrl;

        Platform(String issuer, String clientId, String tokenUrl, String jwksUrl) {
            this.issuer = issuer;
            this.clientId = clientId;
            this.tokenUrl = tokenUrl;
            this.jwksUrl = jwksUrl;
        }

        /// The issuer.
        public String getIssuer() {
            return issuer;
        }

        /// The client id the platform issued to Office.
        public String getClientId() {
            return clientId;
        }

        /// The platform's OAuth 2 token endpoint.
        public String getTokenUrl() {
            return tokenUrl;
        }

        /// The platform's JWKS URL.
        public String getJwksUrl() {
            return jwksUrl;
        }
    }

    /// What a submission produced: the receipt for the workflow event and, for a deep-linking
    /// launch, the page that returns the file to the course (empty otherwise).
    public static final class Result {
        private final String receipt;
        private final String returnPage;

        Result(String receipt, String returnPage) {
            this.receipt = receipt;
            this.returnPage = returnPage;
        }

        /// The receipt.
        public String getReceipt() {
            return receipt;
        }

        /// The auto-posting form the client opens to finish a deep-linking submission, or empty.
        public String getReturnPage() {
            return returnPage;
        }
    }

    /// How long a file link handed to a platform stays valid.
    static final long LINK_SECONDS = 24L * 3600L;

    private final LtiNonces nonces;
    private final ServerSettings settings;
    private final LtiLaunchRecordRepository launches;
    private final Documents documents;
    private final String publicUrl;
    private ToolFactory tools;

    /// The submissions for the configured platforms, signing with the tool key that
    /// `LtiJwksEndpoint` publishes. File links are signed with `office.lti.file-secret`;
    /// when no property sets it the server generates one and keeps it in [ServerSettings],
    /// so links survive a restart. Platforms are those of `office.lti.platforms` and those
    /// an administrator added; both are read on every use, so a change needs no restart.
    public LtiSubmissions(ServerSettings settings, LtiLaunchRecordRepository launches,
            LtiJwksEndpoint keys, Documents documents, LtiUsedNonceRepository usedNonces,
            @Value("${cn1.security.authorizationserver.issuer:}") String publicUrl) throws IOException {
        this.settings = settings;
        this.nonces = new LtiNonces(usedNonces);
        parse(settings.explicit(ServerSettings.LTI_PLATFORMS));
        this.launches = launches;
        this.documents = documents;
        this.tools = keys::tool;
        String base = publicUrl == null ? "" : publicUrl.trim();
        this.publicUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /// Replaces how tools are made, for a deployment that keeps its key elsewhere or a test
    /// that posts to a fake platform.
    public void setToolFactory(ToolFactory tools) {
        this.tools = tools;
    }

    /// The platform registered for an issuer, or null.
    public Platform platform(String issuer) throws IOException {
        return issuer == null ? null : platforms().get(issuer);
    }

    /// A platform record, for the settings API that stores administrator-added platforms.
    public static Platform newPlatform(String issuer, String clientId, String tokenUrl, String jwksUrl) {
        return new Platform(issuer, clientId, tokenUrl, jwksUrl);
    }

    /// Every platform in force: the configured ones, then those an administrator added
    /// whose issuer no property already names.
    public Map<String, Platform> platforms() throws IOException {
        Map<String, Platform> out = parse(settings.stored(ServerSettings.LTI_PLATFORMS));
        out.putAll(parse(settings.explicit(ServerSettings.LTI_PLATFORMS)));
        return out;
    }

    /// The platforms an administrator added, in the stored `office.lti.platforms` form.
    public static String format(Map<String, Platform> platforms) {
        StringBuilder b = new StringBuilder();
        for (Platform p : platforms.values()) {
            if (b.length() > 0) {
                b.append(';');
            }
            b.append(p.getIssuer()).append('|').append(p.getClientId()).append('|')
                    .append(p.getTokenUrl()).append('|').append(p.getJwksUrl());
        }
        return b.toString();
    }

    private byte[] linkSecret() throws IOException {
        return settings.secret(ServerSettings.LTI_FILE_SECRET).getBytes("UTF-8");
    }

    /// Verifies a launch `id_token` for an LTI target against its platform and records it.
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 409 when the target's issuer has no platform configured
    public LtiLaunchRecord launch(String username, SubmitTarget target, String idToken) throws IOException {
        Platform p = platform(target.getIssuer());
        if (p == null) {
            throw new ResponseStatusException(409, "No LTI platform is configured for " + target.getIssuer());
        }
        Jwt launch = new LtiLaunch(p.getJwksUrl(), p.getIssuer(), p.getClientId()).verify(idToken);
        if (!nonces.firstUse(p.getIssuer(), launch.getClaimAsString("nonce"), launch.getClaimAsLong("exp"),
                System.currentTimeMillis() / 1000L)) {
            throw new ResponseStatusException(403, "This launch was already used. Launch again from your course.");
        }
        return record(username, target.getId(), launch);
    }

    /// Records an already verified launch, replacing the user's earlier launch from the same
    /// target.
    public LtiLaunchRecord record(String username, String targetId, Jwt launch) throws IOException {
        LtiLaunchRecord r = find(username, targetId);
        boolean fresh = r == null;
        if (fresh) {
            r = new LtiLaunchRecord();
            r.setId(Ids.next());
            r.setUsername(username);
            r.setTargetId(targetId);
        }
        r.setIssuer(launch.getIssuer());
        r.setSubject(launch.getSubject());
        r.setDeploymentId(launch.getClaimAsString(LtiLaunch.CLAIM + "deployment_id"));
        r.setLineItem(member(launch.getClaim(LtiLaunch.AGS), "lineitem"));
        r.setScopes(scopes(launch.getClaim(LtiLaunch.AGS)));
        Object dl = launch.getClaim(LtiLaunch.DEEP_LINKING);
        r.setDeepLinkReturnUrl(member(dl, "deep_link_return_url"));
        r.setDeepLinkData(member(dl, "data"));
        if (fresh) {
            launches.insert(r);
        } else {
            launches.save(r);
        }
        return r;
    }

    /// Submits a file for the user's last launch from `target`: a PendingManual score on the
    /// launched line item for the launched user.
    ///
    /// #### Returns
    ///
    /// the receipt for the workflow event
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 409 when the user never launched from the target, the
    ///   launch carried no AGS line item with the score scope, or its platform or the tool key
    ///   is not configured; 502 when the platform refuses
    public String submit(String username, SubmitTarget target, String fileName) throws IOException {
        return submit(username, target, fileName, null, null, null).getReceipt();
    }

    /// Submits a file for the user's last launch from `target`. A deep-linking launch keeps
    /// the file, signs a time-limited link to it and answers the `LtiDeepLinkingResponse`
    /// page; any other launch posts a PendingManual score as [#submit(String, SubmitTarget, String)].
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 409 as the score path, or when the file comes from an
    ///   end-to-end encrypted document, which the server must not publish
    public Result submit(String username, SubmitTarget target, String fileName, String contentType, byte[] file,
            String documentId) throws IOException {
        LtiLaunchRecord r = find(username, target.getId());
        if (r == null) {
            throw new ResponseStatusException(409,
                    "Open this assignment from the course first; Office has no LTI launch for it");
        }
        if (!r.getDeepLinkReturnUrl().isEmpty() && file != null) {
            return deepLink(username, r, fileName, contentType, file, documentId);
        }
        return new Result(score(r, fileName), "");
    }

    private Result deepLink(String username, LtiLaunchRecord r, String fileName, String contentType, byte[] file,
            String documentId) throws IOException {
        if (documentId != null && !documentId.isEmpty()) {
            // An end-to-end encrypted document never leaves the server readable; there is no
            // policy that lets the server process one, so this refuses it outright.
            documents.requireProcessable(username, documentId);
        }
        Platform p = platform(r.getIssuer());
        if (p == null) {
            throw new ResponseStatusException(409, "No LTI platform is configured for " + r.getIssuer());
        }
        LtiTool tool = tools.tool(p.getClientId());
        if (tool == null) {
            throw new ResponseStatusException(409, "No LTI tool key is configured");
        }
        String type = contentType == null || contentType.isEmpty() ? "application/octet-stream" : contentType;
        r.setDocumentId(documentId);
        r.setFileName(fileName);
        r.setFileType(type);
        r.setFileData(Base64.encode(file));
        r.setFileVersion(r.getFileVersion() + 1);
        launches.save(r);
        String url = publicUrl + LtiFileEndpoint.PREFIX
                + token(r, System.currentTimeMillis() / 1000L + LINK_SECONDS);
        String jwt = tool.deepLinkingResponse(p.getIssuer(), r.getDeploymentId(),
                r.getDeepLinkData().isEmpty() ? null : r.getDeepLinkData(), url, fileName, type);
        return new Result("deep-linked", LtiTool.autoPostForm(r.getDeepLinkReturnUrl(), jwt));
    }

    /// The signed link token for the record's current file: `id.version.expiry.hmac`, the
    /// HMAC-SHA256 under the link secret covering the record (and so the document), the
    /// file version and the expiry.
    public String token(LtiLaunchRecord r, long expiresAt) throws IOException {
        String payload = r.getId() + "." + r.getFileVersion() + "." + expiresAt;
        return payload + "." + Ids.hex(Crypto.hmacSha256(linkSecret(), payload.getBytes("UTF-8")));
    }

    /// The record whose file `token` names, when the token is authentic, unexpired and for
    /// the current file version; otherwise null.
    public LtiLaunchRecord file(String token, long nowSeconds) throws IOException {
        if (token == null) {
            return null;
        }
        int a = token.indexOf('.');
        int b = a < 0 ? -1 : token.indexOf('.', a + 1);
        int c = b < 0 ? -1 : token.indexOf('.', b + 1);
        if (c < 0) {
            return null;
        }
        String payload = token.substring(0, c);
        byte[] expected = Ids.hex(Crypto.hmacSha256(linkSecret(), payload.getBytes("UTF-8"))).getBytes("UTF-8");
        if (!Crypto.equalsConstantTime(expected, token.substring(c + 1).getBytes("UTF-8"))) {
            return null;
        }
        long expiry;
        int version;
        try {
            version = Integer.parseInt(token.substring(a + 1, b));
            expiry = Long.parseLong(token.substring(b + 1, c));
        } catch (NumberFormatException bad) {
            return null;
        }
        if (nowSeconds > expiry) {
            return null;
        }
        LtiLaunchRecord r = launches.findById(token.substring(0, a));
        if (r == null || r.getFileVersion() != version || r.getFileData().isEmpty()) {
            return null;
        }
        return r;
    }

    private String score(LtiLaunchRecord r, String fileName) throws IOException {
        if (r.getLineItem().isEmpty() || !hasScope(r.getScopes(), LtiTool.SCORE_SCOPE)) {
            throw new ResponseStatusException(409, "The course did not grant Assignment and Grade Services "
                    + "for this assignment (no line item with the score scope), so Office cannot submit to it");
        }
        Platform p = platform(r.getIssuer());
        if (p == null) {
            throw new ResponseStatusException(409, "No LTI platform is configured for " + r.getIssuer());
        }
        LtiTool tool = tools.tool(p.getClientId());
        if (tool == null) {
            throw new ResponseStatusException(409, "No LTI tool key is configured");
        }
        int status = tool.postScore(p.getTokenUrl(), r.getLineItem(), r.getSubject(), Double.NaN, 1, fileName,
                Instant.now().toString());
        return "scored " + status;
    }

    private LtiLaunchRecord find(String username, String targetId) {
        for (LtiLaunchRecord r : launches.findByUsername(username)) {
            if (r.getTargetId().equals(targetId)) {
                return r;
            }
        }
        return null;
    }

    private static String member(Object claim, String name) {
        if (claim instanceof Map) {
            Object v = ((Map<?, ?>) claim).get(name);
            if (v instanceof String) {
                return (String) v;
            }
        }
        return "";
    }

    private static String scopes(Object claim) {
        StringBuilder sb = new StringBuilder();
        if (claim instanceof Map) {
            Object scope = ((Map<?, ?>) claim).get("scope");
            if (scope instanceof List) {
                for (Object s : (List<?>) scope) {
                    if (s instanceof String) {
                        sb.append(sb.length() == 0 ? "" : " ").append((String) s);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static boolean hasScope(String scopes, String scope) {
        int from = 0;
        while (from <= scopes.length()) {
            int sp = scopes.indexOf(' ', from);
            String one = sp < 0 ? scopes.substring(from) : scopes.substring(from, sp);
            if (one.equals(scope)) {
                return true;
            }
            if (sp < 0) {
                return false;
            }
            from = sp + 1;
        }
        return false;
    }

    public static Map<String, Platform> parse(String config) {
        Map<String, Platform> out = new HashMap<>();
        if (config == null) {
            return out;
        }
        int from = 0;
        while (from < config.length()) {
            int semi = config.indexOf(';', from);
            String entry = (semi < 0 ? config.substring(from) : config.substring(from, semi)).trim();
            if (!entry.isEmpty()) {
                String[] f = new String[4];
                int start = 0;
                for (int i = 0; i < 4; i++) {
                    int bar = i == 3 ? -1 : entry.indexOf('|', start);
                    if (i < 3 && bar < 0) {
                        throw new IllegalArgumentException(
                                "office.lti.platforms wants issuer|clientId|tokenUrl|jwksUrl entries");
                    }
                    f[i] = (bar < 0 ? entry.substring(start) : entry.substring(start, bar)).trim();
                    start = bar + 1;
                }
                out.put(f[0], new Platform(f[0], f[1], f[2], f[3]));
            }
            if (semi < 0) {
                break;
            }
            from = semi + 1;
        }
        return out;
    }
}
