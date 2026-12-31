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
package com.codename1.cloud;

import com.codename1.io.JSONParser;
import com.codename1.io.Preferences;
import com.codename1.util.StringUtil;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.io.IOException;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/// Remote configuration and feature flags with defaults, a fetch cache and
/// an explicit activation step.
///
/// Values come from a [RemoteConfigProvider]. [#fetch()] downloads them into a
/// pending set and [#activate()] makes them visible to the getters, so a
/// screen never changes under the user. Both sets are kept in [Preferences]
/// and survive a restart. Keys missing remotely fall back to the defaults.
///
/// ```java
/// final RemoteConfig config = new RemoteConfig(
///         new JsonUrlRemoteConfigProvider("https://example.com/config.json"));
/// Map<String, Object> defaults = new HashMap<String, Object>();
/// defaults.put("welcome_text", "Hello");
/// defaults.put("new_checkout", Boolean.FALSE);
/// config.setDefaults(defaults);
/// config.fetchAndActivate().ready(new SuccessCallback<Boolean>() {
///     public void onSucess(Boolean changed) {
///         Log.p("Checkout flag: " + config.getBoolean("new_checkout"));
///     }
/// });
/// ```
public class RemoteConfig {
    /// The value came from an activated fetch.
    public static final int SOURCE_REMOTE = 2;
    /// The value came from [#setDefaults(Map)].
    public static final int SOURCE_DEFAULT = 1;
    /// No value is known for the key.
    public static final int SOURCE_STATIC = 0;

    private final RemoteConfigProvider provider;
    private final Map<String, String> defaults = new LinkedHashMap<String, String>();
    private Map<String, String> active;
    private long minimumFetchInterval = 12L * 60 * 60 * 1000;

    /// Creates a config backed by a provider and loads the cached values.
    ///
    /// #### Parameters
    ///
    /// - `provider`: the value source
    public RemoteConfig(RemoteConfigProvider provider) {
        this.provider = provider;
        this.active = readMap(key("active"));
    }

    private String key(String name) {
        return "cn1.remoteconfig." + provider.getId() + "." + name;
    }

    /// Sets the values used for keys the provider does not define.
    ///
    /// #### Parameters
    ///
    /// - `values`: keys to values, converted with `String.valueOf`
    public void setDefaults(Map<String, ?> values) {
        defaults.clear();
        Iterator<? extends Map.Entry<String, ?>> it = values.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, ?> e = it.next();
            defaults.put(e.getKey(), e.getValue() == null ? null : String.valueOf(e.getValue()));
        }
    }

    /// Sets how long a fetch stays fresh. A [#fetch()] within this interval of
    /// the previous successful one completes without a request. The default
    /// is twelve hours.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the interval in milliseconds, 0 to always fetch
    public void setMinimumFetchInterval(long millis) {
        this.minimumFetchInterval = millis;
    }

    /// #### Returns
    ///
    /// the time of the last successful fetch, or null
    public Date getLastFetchTime() {
        long t = Preferences.get(key("fetchTime"), 0L);
        return t == 0 ? null : new Date(t);
    }

    /// Downloads values into the pending set, unless the last fetch is still
    /// fresh.
    ///
    /// #### Returns
    ///
    /// completes with true when a request was made
    public AsyncResource<Boolean> fetch() {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        long last = Preferences.get(key("fetchTime"), 0L);
        if (last != 0 && System.currentTimeMillis() - last < minimumFetchInterval) {
            out.complete(Boolean.FALSE);
            return out;
        }
        provider.fetch().ready(new SuccessCallback<Map<String, String>>() {
            @Override
            public void onSucess(Map<String, String> values) {
                Preferences.set(key("pending"), JSONParser.toJson(values));
                Preferences.set(key("fetchTime"), System.currentTimeMillis());
                out.complete(Boolean.TRUE);
            }
        }).except(new ForwardError(out));
        return out;
    }

    /// Makes the pending values visible to the getters.
    ///
    /// #### Returns
    ///
    /// true when the active values changed
    public boolean activate() {
        String pending = Preferences.get(key("pending"), null);
        if (pending == null) {
            return false;
        }
        Map<String, String> next = readMap(key("pending"));
        Preferences.delete(key("pending"));
        boolean changed = !next.equals(active);
        active = next; // NOPMD LateCallback - the server answered after the reset, so it is newer
        Preferences.set(key("active"), pending);
        return changed;
    }

    /// Fetches, then activates.
    ///
    /// #### Returns
    ///
    /// completes with true when the active values changed
    public AsyncResource<Boolean> fetchAndActivate() {
        final AsyncResource<Boolean> out = new AsyncResource<Boolean>();
        fetch().ready(new SuccessCallback<Boolean>() {
            @Override
            public void onSucess(Boolean b) {
                out.complete(Boolean.valueOf(activate()));
            }
        }).except(new ForwardError(out));
        return out;
    }

    /// Forgets the cached values and fetch time.
    public void reset() {
        Preferences.delete(key("pending"));
        Preferences.delete(key("active"));
        Preferences.delete(key("fetchTime"));
        active = new LinkedHashMap<String, String>();
    }

    /// Reads a value as text.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the active value, else the default, else an empty string
    public String getString(String key) {
        // a null value (JSON null from the server, or a null default) falls
        // through, so no getter ever answers null or throws on one
        String a = active.get(key);
        if (a != null) {
            return a;
        }
        String d = defaults.getOrDefault(key, "");
        return d == null ? "" : d;
    }

    /// Reads a value as a flag. `true`, `1`, `yes` and `on` count as true,
    /// ignoring case.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the flag, false when unknown
    public boolean getBoolean(String key) {
        String s = getString(key).trim();
        return "true".equalsIgnoreCase(s) || "1".equals(s) || "yes".equalsIgnoreCase(s) || "on".equalsIgnoreCase(s);
    }

    /// Reads a value as a whole number.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the number, 0 when unknown or not a number
    public long getLong(String key) {
        try {
            return Long.parseLong(getString(key).trim());
        } catch (NumberFormatException e) {
            return (long) getDouble(key);
        }
    }

    /// Reads a value as a decimal number.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// the number, 0 when unknown or not a number
    public double getDouble(String key) {
        try {
            return Double.parseDouble(getString(key).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /// Tells where a value comes from.
    ///
    /// #### Parameters
    ///
    /// - `key`: the key
    ///
    /// #### Returns
    ///
    /// [#SOURCE_REMOTE], [#SOURCE_DEFAULT] or [#SOURCE_STATIC]
    public int getSource(String key) {
        if (active.containsKey(key)) {
            return SOURCE_REMOTE;
        }
        return defaults.containsKey(key) ? SOURCE_DEFAULT : SOURCE_STATIC;
    }

    /// #### Returns
    ///
    /// every key with an active or default value, sorted
    public Set<String> getKeys() {
        Set<String> s = new TreeSet<String>(defaults.keySet());
        s.addAll(active.keySet());
        return s;
    }

    private static Map<String, String> readMap(String pref) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        String json = Preferences.get(pref, null);
        if (json == null) {
            return out;
        }
        try {
            Map m = CloudHttp.parseTyped(StringUtil.getBytes(json));
            Iterator it = m.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                if (e.getValue() != null) {
                    out.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
                }
            }
        } catch (IOException ex) {
            return out;
        }
        return out;
    }

    static Map<String, String> flatten(Object entries) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (entries instanceof Map) {
            Iterator it = ((Map) entries).entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                Object v = e.getValue();
                if (v == null) {
                    // A JSON null is no value: the default stays in force.
                    continue;
                }
                String s;
                if (v instanceof Map || v instanceof java.util.List) {
                    s = JSONParser.toJson(v);
                } else {
                    s = String.valueOf(v);
                }
                out.put(String.valueOf(e.getKey()), s);
            }
        }
        return out;
    }

    private static final class ForwardError implements SuccessCallback<Throwable> {
        private final AsyncResource<Boolean> out;

        ForwardError(AsyncResource<Boolean> out) {
            this.out = out;
        }

        @Override
        public void onSucess(Throwable t) {
            out.error(t);
        }
    }
}
