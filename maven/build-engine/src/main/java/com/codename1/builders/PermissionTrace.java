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
package com.codename1.builders;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Why a build asks for each permission, purpose string, entitlement or capability.
///
/// The builders decide what an application asks for in two halves: a scan of the compiled
/// classes sets a flag per feature, and later steps turn the flags and the build hints into
/// manifest entries. This keeps the thread between the halves. The scan reports each
/// reference it acted on through [#saw]; a step reports what was declared before and after it
/// through [#step], and whatever is new belongs to that feature.
///
/// Working from the difference, rather than from a table of "this class needs that
/// permission", is what keeps the App Advisor honest: it shows what the build does, so a
/// builder change cannot leave it describing the previous one.
///
/// It only records. Nothing a builder writes may depend on it.
public final class PermissionTrace {

    /// One reason for an entry: the API that was referenced and the class that referenced it,
    /// or the build hint that asked for it.
    public static final class Cause {
        private final String api;
        private final String from;
        private final String hint;

        Cause(String api, String from, String hint) {
            this.api = api;
            this.from = from;
            this.hint = hint;
        }

        /// The referenced API, com/codename1/x/Type or com/codename1/x/Type#method; null for a hint.
        public String api() {
            return api;
        }

        /// The internal name of the class holding the reference; null for a hint.
        public String from() {
            return from;
        }

        /// The build hint, without its codename1.arg. prefix; null for a reference.
        public String hint() {
            return hint;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Cause && toString().equals(o.toString());
        }

        @Override
        public int hashCode() {
            return toString().hashCode();
        }

        @Override
        public String toString() {
            return hint != null ? "hint " + hint : api + " from " + from;
        }
    }

    private String scanning;
    private final Map<String, Set<Cause>> features = new LinkedHashMap<String, Set<Cause>>();
    private final Map<String, Set<String>> entries = new LinkedHashMap<String, Set<String>>();

    /// The class whose references follow.
    void scanning(String cls) {
        scanning = cls;
    }

    /// The class being scanned refers to `api`, and that is what turned `feature` on.
    void saw(String feature, String api) {
        causesOf(feature).add(new Cause(api, scanning, null));
    }

    /// A build hint turned `feature` on.
    void hinted(String feature, String hint) {
        causesOf(feature).add(new Cause(null, null, hint));
    }

    /// `feature` is on for the reasons `like` is.
    void sameCauses(String feature, String like) {
        causesOf(feature).addAll(new ArrayList<Cause>(causesOf(like)));
    }

    private Set<Cause> causesOf(String feature) {
        Set<Cause> c = features.get(feature);
        if (c == null) {
            c = new LinkedHashSet<Cause>();
            features.put(feature, c);
        }
        return c;
    }

    /// Everything declared after a step and not before it was declared for `feature`.
    void step(String feature, Collection<String> before, Collection<String> after) {
        for (String entry : after) {
            if (!before.contains(entry)) {
                Set<String> f = entries.get(entry);
                if (f == null) {
                    f = new LinkedHashSet<String>();
                    entries.put(entry, f);
                }
                f.add(feature);
            }
        }
    }

    /// The features an entry was declared for, in the order they declared it.
    public List<String> featuresOf(String entry) {
        Set<String> f = entries.get(entry);
        return f == null ? Collections.<String>emptyList() : new ArrayList<String>(f);
    }

    /// Every reason recorded for an entry.
    public List<Cause> causesOfEntry(String entry) {
        Set<Cause> out = new LinkedHashSet<Cause>();
        for (String f : featuresOf(entry)) {
            Set<Cause> c = features.get(f);
            if (c != null) {
                out.addAll(c);
            }
        }
        return new ArrayList<Cause>(out);
    }

    /// Every feature the scan or a hint turned on.
    public Set<String> features() {
        return Collections.unmodifiableSet(features.keySet());
    }
}
