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

import com.codename1.backend.security.crypto.JwkSource;
import com.codename1.backend.security.oauth2.core.OAuth2TokenValidator;
import com.codename1.backend.security.oauth2.jwt.DefaultJwtDecoder;
import com.codename1.backend.security.oauth2.jwt.Jwt;
import com.codename1.backend.security.oauth2.jwt.JwtAudienceValidator;
import com.codename1.backend.security.oauth2.jwt.JwtException;
import com.codename1.backend.security.oauth2.jwt.JwtIssuerValidator;
import com.codename1.backend.security.oauth2.jwt.JwtValidators;

import java.util.Map;

/// Verifies an LTI 1.3 launch (`id_token`) against the platform's JWKS, as the IMS
/// Security Framework requires: the RS256 signature under a key the platform publishes,
/// `iss` equal to the configured platform issuer, `aud` containing our client id,
/// `exp`/`iat` current, and an LTI message type with version 1.3.0. Canvas and Moodle
/// differ only in the issuer, client id and JWKS URL, which are a target's configuration.
public final class LtiLaunch {
    /// The LTI claim namespace.
    public static final String CLAIM = "https://purl.imsglobal.org/spec/lti/claim/";
    /// The Assignment and Grade Services endpoint claim.
    public static final String AGS = "https://purl.imsglobal.org/spec/lti-ags/claim/endpoint";
    /// The deep-linking settings claim.
    public static final String DEEP_LINKING = "https://purl.imsglobal.org/spec/lti-dl/claim/deep_linking_settings";

    private final DefaultJwtDecoder decoder;

    /// A verifier for one platform.
    @SuppressWarnings("unchecked")
    public LtiLaunch(JwkSource platformKeys, String issuer, String clientId) {
        decoder = DefaultJwtDecoder.withJwkSource(platformKeys).build();
        OAuth2TokenValidator<Jwt> v = JwtValidators.createDefaultWithValidators(
                new JwtIssuerValidator(issuer), new JwtAudienceValidator(clientId));
        decoder.setJwtValidator(v);
    }

    /// A verifier that fetches the platform's keys from its JWKS URL.
    @SuppressWarnings("unchecked")
    public LtiLaunch(String jwksUri, String issuer, String clientId) {
        decoder = DefaultJwtDecoder.withJwkSetUri(jwksUri).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(
                new JwtIssuerValidator(issuer), new JwtAudienceValidator(clientId)));
    }

    /// The verified launch, or an exception saying what is wrong with it.
    public Jwt verify(String idToken) {
        Jwt jwt = decoder.decode(idToken);
        if (!"1.3.0".equals(jwt.getClaimAsString(CLAIM + "version"))) {
            throw new JwtException("Not an LTI 1.3 launch");
        }
        String type = jwt.getClaimAsString(CLAIM + "message_type");
        if (!"LtiResourceLinkRequest".equals(type) && !"LtiDeepLinkingRequest".equals(type)) {
            throw new JwtException("Unsupported LTI message type");
        }
        return jwt;
    }

    /// Where a file submission goes for a verified launch: the deep-link return URL of a
    /// deep-linking request, else the AGS line item, else null.
    public static String submissionUrl(Jwt launch) {
        Object dl = launch.getClaim(DEEP_LINKING);
        if (dl instanceof Map) {
            Object url = ((Map<?, ?>) dl).get("deep_link_return_url");
            if (url instanceof String) {
                return (String) url;
            }
        }
        Object ags = launch.getClaim(AGS);
        if (ags instanceof Map) {
            Object url = ((Map<?, ?>) ags).get("lineitem");
            if (url instanceof String) {
                return (String) url;
            }
        }
        return null;
    }
}
