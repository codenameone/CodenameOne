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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codenameone.office.server.Ids;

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
/// launch's return URL and data are kept on the record for the deep-linking path, which
/// needs a public URL for the file that Office does not serve yet.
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

    private final Map<String, Platform> platforms;
    private final LtiLaunchRecordRepository launches;
    private ToolFactory tools;

    /// The submissions for the configured platforms, signing with the tool key that
    /// `LtiJwksEndpoint` publishes.
    public LtiSubmissions(@Value("${office.lti.platforms:}") String config, LtiLaunchRecordRepository launches,
            LtiJwksEndpoint keys) {
        this.platforms = parse(config);
        this.launches = launches;
        this.tools = keys::tool;
    }

    /// Replaces how tools are made, for a deployment that keeps its key elsewhere or a test
    /// that posts to a fake platform.
    public void setToolFactory(ToolFactory tools) {
        this.tools = tools;
    }

    /// The platform registered for an issuer, or null.
    public Platform platform(String issuer) {
        return issuer == null ? null : platforms.get(issuer);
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
        return record(username, target.getId(),
                new LtiLaunch(p.getJwksUrl(), p.getIssuer(), p.getClientId()).verify(idToken));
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
        LtiLaunchRecord r = find(username, target.getId());
        if (r == null) {
            throw new ResponseStatusException(409,
                    "Open this assignment from the course first; Office has no LTI launch for it");
        }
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

    static Map<String, Platform> parse(String config) {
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
