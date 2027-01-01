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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Joins the facts of every module into one call graph, and keeps the findings whose conditions hold.
final class Graph {
    /// A flag reaches the callers of a method through this many calls, and through an interface with at most
    /// this many implementations: beyond that everything reaches everything, and a finding says nothing.
    private static final Map<String, Integer> DEPTH = Map.of("NOTIFIES", 3, "BLOCKS", 4, "REPAINTS", 6, "ILLEGAL", 1,
            "CONSUMES", 1, "LATER", 8, "WRITES", 1, "REFUSES", 2, "SCANS_QUOTES", 0);
    private static final int IMPLEMENTATIONS = 3;
    private final Map<String, Facts.Method> methods = new HashMap<String, Facts.Method>();
    private final Map<String, Set<String>> held = new HashMap<String, Set<String>>();
    private final Map<String, List<String>> implementations = new HashMap<String, List<String>>();

    Graph(Collection<Facts> all) {
        for (Facts f : all) {
            for (Facts.Method m : f.methods) {
                methods.put(m.key, m);
            }
        }
        Map<String, List<String>> callers = new HashMap<String, List<String>>();
        for (Facts.Method m : methods.values()) {
            for (String o : m.overrides) {
                implementations.computeIfAbsent(o, k -> new ArrayList<String>()).add(m.key);
            }
        }
        for (Facts.Method m : methods.values()) {
            for (String c : m.calls) {
                callers.computeIfAbsent(c, k -> new ArrayList<String>()).add(m.key);
                List<String> own = implementations.get(c);
                if (own != null && own.size() <= IMPLEMENTATIONS) {
                    for (String i : own) {
                        callers.computeIfAbsent(i, k -> new ArrayList<String>()).add(m.key);
                    }
                }
            }
        }
        for (Map.Entry<String, Integer> d : DEPTH.entrySet()) {
            if (!"LATER".equals(d.getKey())) {
                spread(d.getKey(), d.getValue(), callers);
            }
        }
        later();
        recursion();
        Set<String> looped = new HashSet<String>();
        for (Facts.Method m : methods.values()) {
            looped.addAll(m.inLoop);
        }
        held.put("IN_LOOP", down(looped, 3, Map.of()));
        Set<String> same = new HashSet<String>();
        for (Facts.Method m : methods.values()) {
            same.addAll(m.sameText);
            if (held.get("IN_LOOP").contains(m.key)) {
                same.addAll(m.fieldText);
            }
        }
        held.put("SAME_TEXT", same);
        Set<String> late = new HashSet<String>();
        Set<String> answered = new HashSet<String>();
        held.put("GETS_ANSWER", answered);
        Map<String, Set<String>> made = new HashMap<String, Set<String>>();
        for (Facts f : all) {
            for (Map.Entry<String, String> h : f.handed.entrySet()) {
                if (Known.isLater(h.getValue()) || held.get("LATER").contains(h.getValue())) {
                    late.add(h.getKey());
                }
            }
            made.putAll(f.made);
            for (Map.Entry<String, Set<String>> h : f.answers.entrySet()) {
                for (String place : h.getValue()) {
                    if (Known.isLater(place) || held.get("LATER").contains(place)) {
                        answered.add(h.getKey());
                    }
                }
            }
        }
        held.put("RUNS_LATE", down(late, 2, Map.of()));
        Set<String> timed = new HashSet<String>();
        for (Facts.Method m : methods.values()) {
            if (m.flags.contains("HAS_DEADLINE")) {
                timed.add(m.key);
            }
        }
        held.put("UNDER_DEADLINE", down(timed, 5, made));
        for (Facts f : all) {
            for (String mark : f.marks) {
                int colon = mark.indexOf(':');
                held.computeIfAbsent(mark.substring(0, colon), k -> new HashSet<String>()).add(mark.substring(colon + 1));
            }
        }
    }

    /// What these methods reach by their own calls, in so many steps; through a class they make, its methods too.
    private Set<String> down(Set<String> from, int steps, Map<String, Set<String>> made) {
        Set<String> has = new HashSet<String>(from);
        Set<String> edge = from;
        for (int i = 0; i < steps; i++) {
            Set<String> next = new HashSet<String>();
            for (String k : edge) {
                Facts.Method m = methods.get(k);
                if (m != null) {
                    for (String c : m.calls) {
                        if (has.add(c)) {
                            next.add(c);
                        }
                        for (String o : made.getOrDefault(c, Set.of())) {
                            if (has.add(o)) {
                                next.add(o);
                            }
                        }
                    }
                }
            }
            edge = next;
        }
        return has;
    }

    private void spread(String flag, int depth, Map<String, List<String>> callers) {
        Set<String> has = new HashSet<String>();
        List<String> edge = new ArrayList<String>();
        for (Facts.Method m : methods.values()) {
            if (m.flags.contains(flag)) {
                edge.add(m.key);
            }
        }
        has.addAll(edge);
        for (int i = 0; i < depth && !edge.isEmpty(); i++) {
            List<String> next = new ArrayList<String>();
            for (String k : edge) {
                for (String c : callers.getOrDefault(k, List.of())) {
                    if (!methods.get(c).flags.contains("NOT_" + flag) && (!"REPAINTS".equals(flag) || methods.get(c).always.contains(k)) && has.add(c)) {
                        next.add(c);
                    }
                }
            }
            edge = next;
        }
        for (String k : new ArrayList<String>(has)) {
            Facts.Method m = methods.get(k);
            if (m != null) {
                has.addAll(m.overrides);
            }
        }
        held.put(flag, has);
    }

    /// A parameter runs later when it is handed to a place that is known to.
    private void later() {
        Set<String> has = new HashSet<String>();
        held.put("LATER", has);
        boolean more = true;
        for (int i = 0; more && i < DEPTH.get("LATER"); i++) {
            more = false;
            for (Facts.Method m : methods.values()) {
                for (Map.Entry<Integer, Set<String>> p : m.passes.entrySet()) {
                    for (String to : p.getValue()) {
                        if ("now".equals(to) || has.contains(to) || Known.isLater(to)) {
                            more |= !"now".equals(to) && has.add(m.key + "#" + p.getKey());
                        }
                    }
                }
            }
        }
    }

    /// Methods that can reach themselves, by Tarjan's algorithm without recursion.
    private void recursion() {
        Map<String, Integer> index = new HashMap<String, Integer>();
        Map<String, Integer> low = new HashMap<String, Integer>();
        Set<String> on = new HashSet<String>();
        Deque<String> stack = new ArrayDeque<String>();
        Set<String> loops = new HashSet<String>();
        held.put("RECURSES", loops);
        for (String root : methods.keySet()) {
            if (index.containsKey(root)) {
                continue;
            }
            Deque<Object[]> work = new ArrayDeque<Object[]>();
            work.push(new Object[] {root, null});
            while (!work.isEmpty()) {
                Object[] at = work.peek();
                String k = (String) at[0];
                if (at[1] == null) {
                    index.put(k, index.size());
                    low.put(k, index.get(k));
                    stack.push(k);
                    on.add(k);
                    at[1] = methods.get(k).calls.iterator();
                }
                @SuppressWarnings("unchecked")
                java.util.Iterator<String> it = (java.util.Iterator<String>) at[1];
                if (it.hasNext()) {
                    String n = it.next();
                    if (!methods.containsKey(n)) {
                        continue;
                    }
                    if (!index.containsKey(n)) {
                        work.push(new Object[] {n, null});
                    } else if (on.contains(n)) {
                        low.put(k, Math.min(low.get(k), index.get(n)));
                    }
                    continue;
                }
                work.pop();
                if (!work.isEmpty()) {
                    String up = (String) work.peek()[0];
                    low.put(up, Math.min(low.get(up), low.get(k)));
                }
                if (low.get(k).equals(index.get(k))) {
                    List<String> group = new ArrayList<String>();
                    String n;
                    do {
                        n = stack.pop();
                        on.remove(n);
                        group.add(n);
                    } while (!n.equals(k));
                    boolean bounded = false;
                    for (String g : group) {
                        bounded |= methods.get(g).flags.contains("COUNTS_DEPTH");
                    }
                    if (!bounded && (group.size() > 1 || methods.get(k).calls.contains(k))) {
                        loops.addAll(group);
                    }
                }
            }
        }
    }

    boolean holds(Facts.Candidate c) {
        for (String w : c.when()) {
            boolean not = w.charAt(0) == '!';
            int colon = w.indexOf(':');
            String flag = w.substring(not ? 1 : 0, colon);
            String key = w.substring(colon + 1);
            boolean is = held.getOrDefault(flag, Set.of()).contains(key) || "LATER".equals(flag) && Known.isLater(key);
            if (is == not) {
                return false;
            }
        }
        return true;
    }
}
