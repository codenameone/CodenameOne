/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package reviewrules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What one source file says: its methods, and findings that still depend on the methods they call.
final class Facts {
    /// A method by its symbol. Calls made by a lambda or an anonymous class are not its own.
    static final class Method {
        final String key;
        final Set<String> calls = new HashSet<String>();
        /// Those of the calls that do not depend on something optional being there.
        final Set<String> always = new HashSet<String>();
        final Set<String> flags = new HashSet<String>();
        /// Parameter index to the "callee#argument" places it is handed on to.
        final Map<Integer, Set<String>> passes = new HashMap<Integer, Set<String>>();
        final Set<String> overrides = new HashSet<String>();
        /// Calls that are made in a loop, other than to build an error.
        final Set<String> inLoop = new HashSet<String>();

        /// Those of them that are given the same text in every round.
        final Set<String> sameText = new HashSet<String>();

        /// Calls that are given a text this object keeps.
        final Set<String> fieldText = new HashSet<String>();

        Method(String key) {
            this.key = key;
        }
    }

    /// A finding that holds when every condition does: "FLAG:method", or "!FLAG:method" for its absence.
    record Candidate(String rule, String path, long line, List<String> when, String say) { }

    /// What a type or a method is known to be, as "FLAG:key", without spreading to who calls it.
    final Set<String> marks = new HashSet<String>();
    /// A lambda or a method of an anonymous class, and the "callee#argument" place it was handed to.
    final Map<String, String> handed = new HashMap<String, String>();
    /// A method that code handed on calls with what it was itself given, and the places that code was handed to.
    final Map<String, Set<String>> answers = new HashMap<String, Set<String>>();
    /// Methods that a class written in the same file has, by the key of each of its constructors.
    final Map<String, Set<String>> made = new HashMap<String, Set<String>>();
    final List<Method> methods = new ArrayList<Method>();
    final List<Candidate> candidates = new ArrayList<Candidate>();
}
