/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.web;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.Bean;
import com.codename1.backend.annotations.Configuration;
import com.codename1.backend.annotations.Order;
import com.codename1.backend.annotations.Value;
import com.codename1.backend.security.AntPathRequestMatcher;
import com.codename1.backend.security.HttpSecurity;
import com.codename1.backend.security.SecurityFilterChain;
import com.codename1.backend.security.SessionCreationPolicy;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimitKeys;
import java.io.IOException;

/// The security of the web version: pages under `/web` signed in with a
/// cookie session and a form, as any web site is, with CSRF on.
///
/// The app's own sign-in (`/login`, answered with a status for the app) and the
/// bearer-token API (`/api/**`) keep their chains; nothing here overlaps them.
/// A visitor's pages carry no form and read no session, so a shared cache may
/// keep them (see [WebCaching]).
@Configuration
public class WebSecurity {
    public static final String SIGN_IN = "/web/signin";
    public static final String SIGN_OUT = "/web/signout";

    /// The embedded assets: no session, nothing to protect.
    @Bean
    @Order(3)
    public SecurityFilterChain webAssetChain(HttpSecurity http) throws IOException {
        http.securityMatcher("/static/**")
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(c -> c.disable())
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(4)
    public SecurityFilterChain webPageChain(HttpSecurity http,
            @Value("${plaza.signin.per-minute:10}") int signInsPerMinute) throws IOException {
        http.securityMatcher("/web", "/web/**")
            .rateLimit(AntPathRequestMatcher.antMatcher("POST", SIGN_IN),
                    RateLimitKeys.clientAddress(), new InMemoryRateLimiter(signInsPerMinute, 60))
            .authorizeHttpRequests(auth -> auth
                    // Reading is open, as the public feeds are; what changes
                    // something needs a member, and the controller sends a
                    // visitor to the sign-in page rather than a bare 401.
                    .anyRequest().permitAll())
            .formLogin(form -> form
                    .loginPage(SIGN_IN)
                    .loginProcessingUrl(SIGN_IN)
                    .successHandler((request, who) -> HttpServer.Response.text(303, "")
                            .header("Location", "/web")
                            .header("Cache-Control", "no-store"))
                    .failureHandler((request, refused) -> HttpServer.Response.text(303, "")
                            .header("Location", SIGN_IN + "?error=1")
                            .header("Cache-Control", "no-store")))
            .logout(logout -> logout
                    .logoutRequestMatcher(AntPathRequestMatcher.antMatcher("POST", SIGN_OUT))
                    .logoutSuccessUrl("/web"));
        return http.build();
    }
}
