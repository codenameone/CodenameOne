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
package com.codename1.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.SecuredServer.Reply;
import com.codename1.backend.security.core.userdetails.InMemoryUserDetailsManager;
import com.codename1.backend.security.core.userdetails.User;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/// `sessionManagement().maximumSessions(n)`: a sign-in past the limit expires
/// the user's oldest session, or is refused with `maxSessionsPreventsLogin`.
class ConcurrentSessionsTest {
    private static SecuredServer server(boolean prevents) throws Exception {
        Object[] users = {new InMemoryUserDetailsManager(
                User.withUsername("ada").password("{noop}pw").roles("USER").build())};
        return SecuredServer.start(SecuredServer.settings(), "test", users,
                request -> HttpServer.Response.text(200, "home"),
                http -> http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
                        .formLogin(Customizer.withDefaults())
                        .sessionManagement(s -> s.maximumSessions(1)
                                .maxSessionsPreventsLogin(prevents).expiredUrl("/login?expired"))
                        .build());
    }

    private static Map<String, String> browser(SecuredServer server, Map<String, String> jar) {
        Map<String, String> was = new LinkedHashMap<String, String>(server.cookies);
        server.cookies.clear();
        server.cookies.putAll(jar);
        return was;
    }

    @Test
    void aSecondSignInExpiresTheFirstSession() throws Exception {
        try (SecuredServer server = server(false)) {
            assertEquals(302, OAuth2Testing.signIn(server, "ada", "pw").status);
            assertEquals(200, server.get("/").status);
            Map<String, String> first = browser(server, new LinkedHashMap<String, String>());
            assertEquals(302, OAuth2Testing.signIn(server, "ada", "pw").status);
            assertEquals(200, server.get("/").status);
            Map<String, String> second = browser(server, first);
            Reply expired = server.get("/");
            assertEquals(302, expired.status, expired.toString());
            assertEquals("/login?expired", expired.header("Location"));
            // Signed out for good, not just once.
            assertEquals(302, server.get("/").status);
            assertTrue(!"/login?expired".equals(server.get("/").header("Location")));
            browser(server, second);
            assertEquals(200, server.get("/").status);
        }
    }

    @Test
    void preventsLoginRefusesTheSecondSignInUntilTheFirstSignsOut() throws Exception {
        try (SecuredServer server = server(true)) {
            assertEquals(302, OAuth2Testing.signIn(server, "ada", "pw").status);
            Map<String, String> first = browser(server, new LinkedHashMap<String, String>());
            Reply refused = OAuth2Testing.signIn(server, "ada", "pw");
            assertEquals(302, refused.status);
            assertEquals("/login?error", refused.header("Location"));
            assertEquals(302, server.get("/").status);
            Map<String, String> second = browser(server, first);
            assertEquals(200, server.get("/").status);
            Reply page = server.get("/login");
            Reply out = server.post("/logout", OAuth2Testing.form("_csrf",
                    OAuth2Testing.field(page.body, "_csrf")));
            assertEquals(302, out.status, out.toString());
            browser(server, second);
            assertEquals(302, OAuth2Testing.signIn(server, "ada", "pw").status);
            assertEquals(200, server.get("/").status);
        }
    }

    @Test
    void aRememberMeCookiePastTheLimitStaysAnonymous() throws Exception {
        Object[] users = {new InMemoryUserDetailsManager(
                User.withUsername("ada").password("{noop}pw").roles("USER").build())};
        try (SecuredServer server = SecuredServer.start(SecuredServer.settings(), "test", users,
                request -> HttpServer.Response.text(200, "home"),
                http -> http.authorizeHttpRequests(a -> a.anyRequest().authenticated())
                        .csrf(c -> c.disable())
                        .formLogin(Customizer.withDefaults())
                        .rememberMe(r -> r.key("k").userDetailsService(
                                (com.codename1.backend.security.core.userdetails.UserDetailsService) users[0]))
                        .sessionManagement(s -> s.maximumSessions(1).maxSessionsPreventsLogin(true))
                        .build())) {
            assertEquals(302, server.post("/login", "username=ada&password=pw&remember-me=on").status);
            String remembered = server.cookies.get("remember-me");
            assertTrue(remembered != null, server.cookies.toString());
            Map<String, String> jar = new LinkedHashMap<String, String>();
            jar.put("remember-me", remembered);
            browser(server, jar);
            // The first session is live, so the cookie does not sign in a second.
            Reply refused = server.get("/");
            assertEquals(302, refused.status, refused.toString());
        }
    }
}
