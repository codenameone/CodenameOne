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

import com.codename1.backend.Json;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.Web;
import com.codename1.backend.security.crypto.Jwk;
import com.codename1.backend.security.crypto.JwkSet;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtEncoder;
import com.codename1.backend.security.oauth2.jwt.JwtClaimsSet;
import com.codename1.backend.security.oauth2.jwt.JwtEncoderParameters;
import com.codename1.backend.security.oauth2.server.authorization.AuthorizationServerKeys;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The tool side of LTI 1.3 Advantage: what Office sends to a platform (Canvas, Moodle)
/// after a verified [LtiLaunch].
///
/// - **Assignment and Grade Services.** The tool proves itself with a JWT client
///   assertion signed RS256 by its private key (RFC 7523), exchanges it for an access token
///   at the platform's token endpoint with the client-credentials grant, and POSTs a score
///   to the line item's `/scores` endpoint as `application/vnd.ims.lis.v1.score+json`.
/// - **Deep Linking.** The answer to an `LtiDeepLinkingRequest` is an
///   `LtiDeepLinkingResponse` JWT, signed the same way, carrying one `file` content item,
///   and delivered by the browser in a form that posts itself to the return URL.
///
/// The platform verifies both signatures against the tool's JWKS, which [#jwks] renders
/// and `LtiJwksEndpoint` publishes.
public final class LtiTool {
    /// The AGS scope for posting scores.
    public static final String SCORE_SCOPE = "https://purl.imsglobal.org/spec/lti-ags/scope/score";
    /// The media type of an AGS score.
    public static final String SCORE_TYPE = "application/vnd.ims.lis.v1.score+json";
    /// The RFC 7523 client assertion type.
    public static final String ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

    /// Sends one HTTP POST; the default is [Web#request], a test hands in a fake platform.
    public interface Http {
        /// Posts a body and answers the platform's status and body.
        Reply post(String url, List<String> headers, byte[] body) throws IOException;

        /// Sends one HTTP GET. A fake platform that only takes posts answers 501.
        default Reply get(String url, List<String> headers) throws IOException {
            return new Reply(501, "");
        }
    }

    /// What the platform answered.
    public static final class Reply {
        private final int status;
        private final String body;
        private final String link;

        /// A reply.
        public Reply(int status, String body) {
            this(status, body, null);
        }

        /// A reply carrying the platform's `Link` header, which a paged
        /// service uses to name the next page.
        public Reply(int status, String body, String link) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.link = link == null ? "" : link;
        }

        /// The `Link` header, empty when the platform sent none.
        public String getLink() {
            return link;
        }

        /// The HTTP status.
        public int getStatus() {
            return status;
        }

        /// The body as text.
        public String getBody() {
            return body;
        }

        boolean isSuccess() {
            return status >= 200 && status < 300;
        }
    }

    private static final int MAX_ROSTER_PAGES = 50;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Jwk key;
    private final String clientId;
    private final DefaultJwtEncoder encoder;
    private final Http http;

    /// A tool that signs with `key` (an RSA private JWK) as `clientId`, posting through
    /// `http`.
    public LtiTool(Jwk key, String clientId, Http http) {
        this.key = AuthorizationServerKeys.usable(key, "LTI tool key");
        this.clientId = clientId;
        this.encoder = new DefaultJwtEncoder(AuthorizationServerKeys.of(Collections.singletonList(this.key)));
        this.http = http;
    }

    /// A tool that posts with [Web#request].
    public LtiTool(Jwk key, String clientId) {
        this(key, clientId, new Http() {
            @Override
            public Reply post(String url, List<String> headers, byte[] body) throws IOException {
                Web.Result r = Web.request("POST", url, headers, body);
                return new Reply(r.getStatus(), r.getBodyAsString());
            }

            @Override
            public Reply get(String url, List<String> headers) throws IOException {
                Web.Result r = Web.request("GET", url, headers, null);
                StringBuilder link = new StringBuilder();
                for (Object v : r.getHeaderValues("link")) {
                    link.append(link.length() == 0 ? "" : ", ").append(v);
                }
                return new Reply(r.getStatus(), r.getBodyAsString(), link.toString());
            }
        });
    }

    /// The Names and Role Provisioning Services scope.
    public static final String ROSTER_SCOPE =
            "https://purl.imsglobal.org/spec/lti-nrps/scope/contextmembership.readonly";
    /// The Names and Role Provisioning Services membership container media type.
    public static final String ROSTER_TYPE = "application/vnd.ims.lti-nrps.v2.membershipcontainer+json";

    /// Fetches a course roster from the platform's Names and Role Provisioning
    /// Services endpoint (the launch's `context_memberships_url`) with a
    /// service token, as members keyed by their LTI `user_id`: the external id
    /// [com.codenameone.office.server.scim.GroupDirectory#syncLti] matches on,
    /// so a member the platform renamed stays matched. The user name is the
    /// member's e-mail when the platform shares it. An `Instructor` (or
    /// `Administrator`) role makes a lead. Inactive members are left out. The
    /// `Link: rel="next"` header is followed, on the same origin only, for at most
    /// 50 pages, so a roster longer than the platform's page size is read whole.
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 502 when the platform refuses
    public List<com.codenameone.office.api.MemberDto> roster(String tokenUrl, String membershipsUrl)
            throws IOException {
        String token = accessToken(tokenUrl, ROSTER_SCOPE);
        List<String> headers = new ArrayList<>();
        headers.add("Accept: " + ROSTER_TYPE);
        headers.add("Authorization: Bearer " + token);
        List<com.codenameone.office.api.MemberDto> out = new ArrayList<>();
        String url = membershipsUrl;
        List<String> seen = new ArrayList<>();
        for (int page = 0; url != null && page < MAX_ROSTER_PAGES; page++) {
            seen.add(url);
            Reply r = http.get(url, headers);
            if (!r.isSuccess()) {
                throw new ResponseStatusException(502, "The platform's roster endpoint answered " + r.getStatus());
            }
            addMembers(r.getBody(), out);
            url = nextPage(r.getLink(), membershipsUrl);
            if (url != null && seen.contains(url)) {
                url = null;
            }
        }
        return out;
    }

    private static void addMembers(String body, List<com.codenameone.office.api.MemberDto> out)
            throws IOException {
        Object members = Json.parseObject(body).get("members");
        if (!(members instanceof List)) {
            return;
        }
        for (Object o : (List<?>) members) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map<?, ?> m = (Map<?, ?>) o;
            Object id = m.get("user_id");
            Object status = m.get("status");
            if (!(id instanceof String) || ((String) id).isEmpty()
                    || status instanceof String && !"Active".equals(status)) {
                continue;
            }
            Object email = m.get("email");
            String user = email instanceof String ? (String) email : "";
            out.add(new com.codenameone.office.api.MemberDto(user, lead(m.get("roles")) ? "lead" : "member",
                    "lti", (String) id, 0L, 0L));
        }
    }

    /// The `rel="next"` target of an RFC 8288 `Link` header, or null when there is
    /// none. It is followed only on the origin the roster was asked from: the
    /// request carries the service token, which a platform's header must not be
    /// able to send elsewhere.
    static String nextPage(String link, String membershipsUrl) {
        int at = 0;
        while (link != null && at < link.length()) {
            int open = link.indexOf('<', at);
            int close = open < 0 ? -1 : link.indexOf('>', open);
            if (close < 0) {
                return null;
            }
            int end = link.indexOf(',', close);
            if (end < 0) {
                end = link.length();
            }
            String params = link.substring(close + 1, end);
            if (params.indexOf("rel=\"next\"") >= 0 || params.indexOf("rel=next") >= 0) {
                String next = link.substring(open + 1, close).trim();
                String origin = origin(membershipsUrl);
                return origin.length() > 0 && next.startsWith(origin)
                        && (next.length() == origin.length() || next.charAt(origin.length()) == '/')
                        ? next : null;
            }
            at = end + 1;
        }
        return null;
    }

    private static String origin(String url) {
        int scheme = url.indexOf("://");
        if (scheme < 0) {
            return "";
        }
        int slash = url.indexOf('/', scheme + 3);
        return slash < 0 ? url : url.substring(0, slash);
    }

    private static boolean lead(Object roles) {
        if (!(roles instanceof List)) {
            return false;
        }
        for (Object r : (List<?>) roles) {
            if (r instanceof String && (((String) r).endsWith("Instructor")
                    || ((String) r).endsWith("#Administrator") || "Administrator".equals(r))) {
                return true;
            }
        }
        return false;
    }

    /// The tool's public JWK Set, as the platform fetches it.
    public String jwks() {
        return Json.write(JwkSet.of(key).toPublicJson());
    }

    /// The RFC 7523 client assertion for a token request: `iss` and `sub` the client id,
    /// `aud` the token endpoint, valid five minutes, with a fresh `jti`.
    public String clientAssertion(String tokenUrl) {
        long now = System.currentTimeMillis() / 1000L;
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(clientId).subject(clientId).audience(tokenUrl)
                .issuedAt(now).expiresAt(now + 300).claim("jti", nonce()).build();
        return sign(claims);
    }

    /// Exchanges a fresh client assertion for an access token.
    ///
    /// #### Throws
    ///
    /// - `ResponseStatusException`: 502 when the platform refuses or answers no token
    public String accessToken(String tokenUrl, String scope) throws IOException {
        String form = "grant_type=client_credentials&client_assertion_type=" + encode(ASSERTION_TYPE)
                + "&client_assertion=" + encode(clientAssertion(tokenUrl)) + "&scope=" + encode(scope);
        List<String> headers = new ArrayList<>();
        headers.add("Content-Type: application/x-www-form-urlencoded");
        headers.add("Accept: application/json");
        Reply r = http.post(tokenUrl, headers, form.getBytes("UTF-8"));
        if (!r.isSuccess()) {
            throw new ResponseStatusException(502, "The platform's token endpoint answered " + r.getStatus());
        }
        Object token = Json.parseObject(r.getBody()).get("access_token");
        if (!(token instanceof String) || ((String) token).isEmpty()) {
            throw new ResponseStatusException(502, "The platform answered no access token");
        }
        return (String) token;
    }

    /// The scores endpoint of a line item: its URL with `/scores` added to the path,
    /// ahead of any query.
    public static String scoresUrl(String lineItem) {
        int q = lineItem.indexOf('?');
        String path = q < 0 ? lineItem : lineItem.substring(0, q);
        String query = q < 0 ? "" : lineItem.substring(q);
        if (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path + "/scores" + query;
    }

    /// The JSON body of an AGS score for a submitted file. A `given` that is NaN leaves
    /// `scoreGiven` out, as a submission awaiting manual grading should: a 0 would show in
    /// the gradebook as a grade.
    public static String scoreBody(String userId, double given, double maximum, String comment,
            String timestamp) {
        Map<String, Object> score = new LinkedHashMap<>();
        score.put("userId", userId);
        if (!Double.isNaN(given)) {
            score.put("scoreGiven", Double.valueOf(given));
        }
        score.put("scoreMaximum", Double.valueOf(maximum));
        score.put("comment", comment);
        score.put("timestamp", timestamp);
        score.put("activityProgress", "Submitted");
        score.put("gradingProgress", "PendingManual");
        return Json.write(score);
    }

    /// Gets a token and posts a score to the line item.
    ///
    /// #### Returns
    ///
    /// the platform's HTTP status
    public int postScore(String tokenUrl, String lineItem, String userId, double given, double maximum,
            String comment, String timestamp) throws IOException {
        String token = accessToken(tokenUrl, SCORE_SCOPE);
        List<String> headers = new ArrayList<>();
        headers.add("Content-Type: " + SCORE_TYPE);
        headers.add("Authorization: Bearer " + token);
        Reply r = http.post(scoresUrl(lineItem), headers,
                scoreBody(userId, given, maximum, comment, timestamp).getBytes("UTF-8"));
        if (!r.isSuccess()) {
            throw new ResponseStatusException(502, "The platform's score endpoint answered " + r.getStatus());
        }
        return r.getStatus();
    }

    /// The `LtiDeepLinkingResponse` JWT returning one file: `iss` the client id, `aud` the
    /// platform, the request's deployment id and `data` echoed, signed with the tool key.
    public String deepLinkingResponse(String platformIssuer, String deploymentId, String data, String fileUrl,
            String title, String mediaType) {
        long now = System.currentTimeMillis() / 1000L;
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "file");
        item.put("url", fileUrl);
        item.put("title", title);
        item.put("mediaType", mediaType);
        List<Object> items = new ArrayList<>();
        items.add(item);
        JwtClaimsSet.Builder b = JwtClaimsSet.builder().issuer(clientId).audience(platformIssuer).issuedAt(now)
                .expiresAt(now + 300).claim("nonce", nonce())
                .claim(LtiLaunch.CLAIM + "message_type", "LtiDeepLinkingResponse")
                .claim(LtiLaunch.CLAIM + "version", "1.3.0")
                .claim(LtiLaunch.CLAIM + "deployment_id", deploymentId)
                .claim("https://purl.imsglobal.org/spec/lti-dl/claim/content_items", items);
        if (data != null) {
            b.claim("https://purl.imsglobal.org/spec/lti-dl/claim/data", data);
        }
        return sign(b.build());
    }

    /// The page that delivers a deep-linking response: a form posting `JWT` to the return
    /// URL, submitted on load.
    public static String autoPostForm(String returnUrl, String jwt) {
        return "<!doctype html>\n<html><head><meta charset=\"utf-8\"><title>Returning to the course</title>"
                + "</head><body onload=\"document.forms[0].submit()\">\n<form method=\"post\" action=\""
                + escape(returnUrl) + "\">\n<input type=\"hidden\" name=\"JWT\" value=\"" + escape(jwt)
                + "\">\n<noscript><button type=\"submit\">Continue</button></noscript>\n</form>\n</body></html>\n";
    }

    private String sign(JwtClaimsSet claims) {
        return encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
    }

    private static String nonce() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        StringBuilder sb = new StringBuilder(32);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        }
        return sb.toString();
    }

    /// `application/x-www-form-urlencoded` encoding of UTF-8 text.
    static String encode(String s) {
        StringBuilder out = new StringBuilder(s.length() + 16);
        byte[] bytes;
        try {
            bytes = s.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible.getMessage()); //NOPMD PreserveStackTrace - UTF-8 is always present
        }
        for (byte x : bytes) {
            int c = x & 0xff;
            if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '.'
                    || c == '_' || c == '*') {
                out.append((char) c);
            } else {
                out.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 15, 16)));
            }
        }
        return out.toString();
    }

    private static String escape(String s) {
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }
}
