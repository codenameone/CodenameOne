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
package com.codename1.payment.terminal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Creates terminals by provider ID, so the checkout code does not name a
/// provider. The app registers the providers it ships, each with its own
/// `register()` call; a provider that is never registered is never linked
/// into the app.
///
/// ```java
/// com.codename1.payment.terminal.zvt.ZvtTerminal.register();
/// TerminalSettings settings = new TerminalSettings().set("host", "192.168.1.40");
/// PaymentTerminal t = TerminalRegistry.create("zvt", settings);
/// ```
///
/// The registry is meant to be filled once at startup, on the EDT.
public final class TerminalRegistry {
    private static final Map<String, TerminalFactory> FACTORIES = new HashMap<String, TerminalFactory>();

    private TerminalRegistry() {
    }

    /// Registers a provider, replacing an earlier one with the same ID.
    ///
    /// #### Parameters
    ///
    /// - `providerId`: the ID used in settings, such as "square"
    /// - `factory`: creates the provider's terminals
    public static void register(String providerId, TerminalFactory factory) {
        if (providerId == null || factory == null) {
            throw new IllegalArgumentException("providerId and factory are required");
        }
        FACTORIES.put(providerId, factory);
    }

    /// Whether a provider is registered.
    ///
    /// #### Parameters
    ///
    /// - `providerId`: the provider
    ///
    /// #### Returns
    ///
    /// true when [#create(String, TerminalSettings)] can create it
    public static boolean isRegistered(String providerId) {
        return FACTORIES.containsKey(providerId);
    }

    /// The registered provider IDs, sorted, for a configuration screen.
    ///
    /// #### Returns
    ///
    /// the IDs
    public static List<String> getProviderIds() {
        List<String> out = new ArrayList<String>(FACTORIES.keySet());
        Collections.sort(out);
        return out;
    }

    /// Creates a terminal.
    ///
    /// #### Parameters
    ///
    /// - `providerId`: a registered provider
    /// - `settings`: its settings
    ///
    /// #### Returns
    ///
    /// the terminal
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for an unknown provider or a missing setting
    public static PaymentTerminal create(String providerId, TerminalSettings settings) {
        TerminalFactory f = FACTORIES.get(providerId);
        if (f == null) {
            throw new IllegalArgumentException("No terminal provider registered as " + providerId);
        }
        return f.create(settings == null ? new TerminalSettings() : settings);
    }
}
