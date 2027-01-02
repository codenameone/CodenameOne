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
package com.codename1.impl.javase;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;

/// Finds broken animations while the clock is frozen. The project skill's `DumpForm.java`, which also
/// runs against older releases, has this same class within it, and `AnimationWatchTest` holds them equal.
final class AnimationWatch {
    /// Told when something was laid out in the middle of its animation, while it is still like that.
    interface Flash {
        void laidOut(Form f) throws java.io.IOException;
    }

    /// One thing that is wrong, in the words of the `PROBLEM` line of a film.
    static final class Problem {
        final long at;
        final String kind;
        final String component;
        /// The application's line that did it, or null.
        final StackTraceElement line;
        final String what;

        Problem(long at, String kind, String component, StackTraceElement line, String what) {
            this.at = at;
            this.kind = kind;
            this.component = component;
            this.line = line;
            this.what = what;
        }
    }

    private final String appPackage;
    private final Flash flash;
    /// Filled on the EDT, and read from elsewhere too: in a form transition the EDT answers nobody.
    private final java.util.List<Problem> problems =
            java.util.Collections.synchronizedList(new java.util.ArrayList<Problem>());
    /// Where the last layout put everything. Animations are not in it.
    private final java.util.Map<Component, int[]> put = new java.util.WeakHashMap<Component, int[]>();
    /// Who laid a container out so that something in it is elsewhere, and when.
    private final java.util.Map<Container, StackTraceElement[]> laidOut =
            new java.util.WeakHashMap<Container, StackTraceElement[]>();
    private long laidOutAt;
    /// Who began to animate a container.
    private final java.util.Map<Container, StackTraceElement[]> began =
            new java.util.WeakHashMap<Container, StackTraceElement[]>();
    /// Where everything was at the last look.
    private java.util.Map<Component, int[]> was = new java.util.IdentityHashMap<Component, int[]>();
    private java.util.List<Morph> morphs = new java.util.ArrayList<Morph>();
    private final java.util.Map<Object, Boolean> seen = new java.util.WeakHashMap<Object, Boolean>();
    private Throwable failed;
    /// Set while something is painted for a picture: what that lays out is not the application's doing.
    boolean painting;

    AnimationWatch(String appPackage, Flash flash) {
        this.appPackage = appPackage;
        this.flash = flash;
    }

    /// Has the framework tell what it lays out, or no longer; false on a release that cannot. On the EDT.
    boolean trace(boolean on) {
        try {
            java.lang.reflect.Method m = Container.class.getDeclaredMethod("setLayoutTrace",
                    com.codename1.util.SuccessCallback.class);
            m.setAccessible(true);
            m.invoke(null, on ? new com.codename1.util.SuccessCallback<Container>() {
                public void onSucess(Container c) {
                    laidOut(c);
                }
            } : null);
            return true;
        } catch (ReflectiveOperationException olderRelease) {
            return false;
        }
    }

    /// What went wrong in here, which is not the application's doing, or null.
    Throwable getFailure() {
        return failed;
    }

    /// Each problem once, as it was first found at `since` or later.
    java.util.List<Problem> getProblems(long since) {
        java.util.Map<String, Problem> first = new java.util.LinkedHashMap<String, Problem>();
        for (Problem p : problems.toArray(new Problem[0])) {
            String key = p.kind + " " + p.component + " " + p.line;
            if (p.at >= since && !first.containsKey(key)) {
                first.put(key, p);
            }
        }
        return new java.util.ArrayList<Problem>(first.values());
    }

    /// Everything from here on is of a new action.
    void begin(Form f) {
        problems.clear();
        morphs.clear();
        laidOut.clear();
        was = places(f);
        put.putAll(was);
    }

    /// The animation clock, by name: the releases without one are of no use to a film, but have to run this.
    private static Object clock(String method) {
        try {
            return Class.forName("com.codename1.ui.animations.AnimationTime").getMethod(method).invoke(null);
        } catch (ReflectiveOperationException none) {
            return null;
        }
    }

    private static long now() {
        Object t = clock("now");
        return t instanceof Long ? ((Long) t).longValue() : System.currentTimeMillis();
    }

    private void laidOut(Container c) {
        if (painting || failed != null) {
            return;
        }
        try {
            StackTraceElement[] stack = null;
            if (Boolean.TRUE.equals(clock("isOverridden"))) {
                stack = inThisTurn(new Throwable().getStackTrace());
                for (StackTraceElement e : stack) {
                    // These lay out to learn where things go and put them back, or are through.
                    if (e.getClassName().startsWith("com.codename1.ui.Container")
                            && (e.getMethodName().startsWith("animate") || e.getMethodName().startsWith("morph")
                            || e.getClassName().endsWith("$MorphAnimation"))) {
                        if (application(stack) != null) {
                            // Not as it ends, when it lays out once more by itself.
                            began.put(c, stack);
                        }
                        return;
                    }
                }
            }
            // The first layout there is moves nothing: it is how the screen comes up.
            boolean known = c.getComponentCount() == 0;
            boolean different = false;
            for (int i = 0; i < c.getComponentCount(); i++) {
                Component k = c.getComponentAt(i);
                int[] before = put.put(k, bounds(k));
                known |= before != null;
                different |= before == null || isFar(before, bounds(k), 0);
            }
            if (stack == null) {
                return;
            }
            if (laidOutAt != now()) {
                laidOut.clear();
                laidOutAt = now();
            }
            if (known && different) {
                laidOut.put(c, stack);
            }
            flashes(c, stack);
        } catch (Exception e) {
            failed = e;
        }
    }

    /// What the EDT is doing now. Below that is what waits for it, as `animateLayoutAndWait` does.
    private static StackTraceElement[] inThisTurn(StackTraceElement[] stack) {
        for (int i = 0; i < stack.length; i++) {
            if (stack[i].getMethodName().equals("edtLoopImpl")) {
                return java.util.Arrays.copyOf(stack, i);
            }
        }
        return stack;
    }

    /// Whether the animation under way puts everything back before the next paint: a `UITimer` runs right
    /// before the animations do.
    private static boolean isPutBack(StackTraceElement[] stack) {
        boolean back = false;
        for (StackTraceElement e : stack) {
            if (e.getMethodName().equals("updateAnimations")) {
                return false;
            }
            back |= e.getMethodName().equals("repaintAnimations");
        }
        return back;
    }

    private void flashes(Container c, StackTraceElement[] stack) throws java.io.IOException {
        Form f = Display.getInstance().getCurrent();
        java.util.List<Morph> all = running(f, new java.util.ArrayList<Object>());
        // The others wait for the first, and nothing puts those back.
        Object first = f == null || !isPutBack(stack) ? null : first(f);
        for (Morph m : all) {
            if (first != null && m.within == first) {
                continue;
            }
            for (int i = 0; i < m.parts.size(); i++) {
                Component k = m.parts.get(i);
                if (k != null && k.getParent() == c && !m.isOver() && isFar(bounds(k), m.at(i), 2)
                        && isSeen(k, bounds(k), m.at(i))) {
                    problem("laid-out", k, stack, "laid out while it was moving, so it shows at its end for a moment");
                    if (flash != null) {
                        flash.laidOut(f);
                    }
                    return;
                }
            }
        }
    }

    /// Looks at the screen after the EDT has drawn the current time, on the EDT, and says whether an
    /// animation is under way. `others` gets those that move no component, as a transition of `replace`.
    boolean look(Form f, java.util.List<Object> others) {
        java.util.List<Morph> now = running(f, others);
        for (Morph m : now) {
            if (seen.put(m.animation, Boolean.TRUE) != null) {
                continue;
            }
            // Whoever laid it out first left the animation nothing to do.
            if (m.isStill() && laidOut.containsKey(m.of) && laidOutAt == now()) {
                problem("nothing-to-animate", m.of, laidOut.get(m.of),
                        "laid out before its animation began, which then had nothing left to move");
            }
            for (int i = 0; i < m.parts.size(); i++) {
                int[] to = m.end(i, false);
                if (m.parts.get(i) != null && !isFar(m.end(i, true), new int[4], 0) && to[2] > 0 && to[3] > 0) {
                    problem("from-corner", m.parts.get(i), began.get(m.of),
                            "new, and had no place to start from, so it grows out of the corner");
                }
            }
        }
        java.util.Map<Component, int[]> places = places(f);
        for (Morph m : morphs) {
            jump(m, now, places);
        }
        morphs = new java.util.ArrayList<Morph>();
        for (Morph m : now) {
            if (!m.isOver()) {
                morphs.add(m);
            }
        }
        was = places;
        return !morphs.isEmpty() || !others.isEmpty();
    }

    /// What was put elsewhere at once as `m` ended: something it did not move, or not to there.
    private void jump(Morph m, java.util.List<Morph> now, java.util.Map<Component, int[]> places) {
        // What an animation that is not over has still to move is not where it belongs.
        java.util.Map<Component, Boolean> later = new java.util.IdentityHashMap<Component, Boolean>();
        for (Morph n : now) {
            if (n.isOver()) {
                continue;
            }
            if (n.animation == m.animation) {
                return;
            }
            for (Component k : n.parts) {
                later.put(k, Boolean.TRUE);
            }
        }
        java.util.Map<Component, Boolean> moved = new java.util.IdentityHashMap<Component, Boolean>();
        for (int i = 0; i < m.parts.size(); i++) {
            Component k = m.parts.get(i);
            if (k == null) {
                continue;
            }
            moved.put(k, Boolean.TRUE);
            if (places.containsKey(k) && !isWithin(k, later) && isFar(places.get(k), m.end(i, false), 2)
                    && isSeen(k, places.get(k), m.end(i, false))) {
                problem("jump", k, began.get(m.of), "in another place than its animation took it to, once that ended");
                return;
            }
        }
        for (java.util.Map.Entry<Component, int[]> e : places.entrySet()) {
            int[] before = was.get(e.getKey());
            if (before == null || !isFar(before, e.getValue(), 2)) {
                continue;
            }
            if (!isWithin(e.getKey(), moved) && !isWithin(e.getKey(), later)
                    && isSeen(e.getKey(), before, e.getValue())) {
                problem("jump", m.of, began.get(m.of), "animated by itself, and what is around it jumped when that"
                        + " ended; animate the container that holds both");
                return;
            }
        }
    }

    private static boolean isWithin(Component k, java.util.Map<Component, Boolean> some) {
        for (Component c = k; c != null; c = c.getParent()) {
            if (some.containsKey(c)) {
                return true;
            }
        }
        return false;
    }

    /// Whether anybody sees that `k` is at `a` and not at `b`: not what is scrolled out of view or hidden, nor
    /// that something got longer below the part of it that shows.
    private static boolean isSeen(Component k, int[] a, int[] b) {
        int[] one = shown(k, a);
        int[] two = shown(k, b);
        return one != null && two != null && (a[0] != b[0] || a[1] != b[1]) || (one == null) != (two == null)
                || one != null && two != null && isFar(one, two, 2);
    }

    /// What is on the screen of `k` when it is at `at`, as left, top, right and bottom, or null.
    private static int[] shown(Component k, int[] at) {
        int x = at[0];
        int y = at[1];
        int right = x + at[2];
        int bottom = y + at[3];
        boolean visible = k.isVisible();
        for (Container p = k.getParent(); p != null && visible; p = p.getParent()) {
            x = Math.max(0, x - p.getScrollX());
            y = Math.max(0, y - p.getScrollY());
            right = Math.min(p.getWidth(), right - p.getScrollX());
            bottom = Math.min(p.getHeight(), bottom - p.getScrollY());
            visible = p.isVisible() && right > x && bottom > y;
            x += p.getX();
            right += p.getX();
            y += p.getY();
            bottom += p.getY();
        }
        return visible ? new int[]{x, y, right, bottom} : null;
    }

    /// The innermost line of the application's own code, or null.
    private StackTraceElement application(StackTraceElement[] stack) {
        for (int i = 0; stack != null && i < stack.length; i++) {
            String n = stack[i].getClassName();
            boolean framework = n.startsWith("com.codename1.") && !(appPackage.startsWith("com.codename1.")
                    && n.startsWith(appPackage));
            if (!framework && !n.startsWith("DumpForm") && !n.startsWith("java.") && !n.startsWith("jdk.")
                    && !n.startsWith("sun.")) {
                return stack[i];
            }
        }
        return null;
    }

    private void problem(String kind, Component c, StackTraceElement[] stack, String what) {
        StackTraceElement at = application(stack);
        String name = c.getName() != null && c.getName().length() > 0 ? "#" + c.getName()
                : c instanceof com.codename1.ui.Label ? ((com.codename1.ui.Label) c).getText() : "";
        String type = c.getClass().getSimpleName();
        String of = ((type.length() == 0 ? "Container" : type) + " " + (name == null ? "" : name))
                .replaceAll("\\s+", " ").trim();
        Problem last = problems.isEmpty() ? null : problems.get(problems.size() - 1);
        if (last == null || last.at != now() || !last.kind.equals(kind) || !last.component.equals(of)
                || !String.valueOf(last.line).equals(String.valueOf(at))) {
            problems.add(new Problem(now(), kind, of, at, what));
        }
    }

    /// The layout animations of a form that are under way; whatever else is, goes into `others`.
    private static java.util.List<Morph> running(Form f, java.util.List<Object> others) {
        java.util.List<Morph> out = new java.util.ArrayList<Morph>();
        for (Object a : animations(f)) {
            collect(a, a, out, others);
        }
        return out;
    }

    private static java.util.List<Object> animations(Form f) {
        Object all = f == null ? null : field(f.getAnimationManager(), "anims");
        return all instanceof java.util.List ? new java.util.ArrayList<Object>((java.util.List<?>) all)
                : new java.util.ArrayList<Object>();
    }

    /// The one that is under way: they run one after the other.
    private static Object first(Form f) {
        java.util.List<Object> all = animations(f);
        return all.isEmpty() ? null : all.get(0);
    }

    private static void collect(Object a, Object within, java.util.List<Morph> out, java.util.List<Object> others) {
        Object parts = field(a, "anims");
        if (parts instanceof Object[]) {
            int turn = turn((Object[]) parts, field(a, "sequence"));
            for (int i = 0; i < ((Object[]) parts).length; i++) {
                Object p = ((Object[]) parts)[i];
                // Of a sequence one is moved on, and nothing puts back what the others are to move.
                collect(p, turn < 0 || turn == i ? within : p, out, others);
            }
        } else if (a.getClass().getName().endsWith("$MorphAnimation")) {
            Morph m = new Morph(a, within);
            if (m.of != null && m.motions != null) {
                out.add(m);
            }
        } else {
            others.add(a);
        }
    }

    /// Which of a sequence is under way, or -1 when they all are.
    private static int turn(Object[] parts, Object sequence) {
        int at = sequence instanceof Integer ? Math.min(((Integer) sequence).intValue(), parts.length - 1) : -1;
        while (at >= 0 && at < parts.length - 1 && Boolean.TRUE.equals(field(parts[at], "finished"))) {
            at++;
        }
        return at;
    }

    /// A private field of the framework, or null where this release has none of that name.
    static Object field(Object of, String name) {
        for (Class<?> c = of.getClass(); c != null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(of);
            } catch (NoSuchFieldException above) {
                continue;
            } catch (IllegalAccessException closed) {
                return null;
            }
        }
        return null;
    }

    private static boolean isFar(int[] a, int[] b, int by) {
        for (int i = 0; i < 4; i++) {
            if (Math.abs(a[i] - b[i]) > by) {
                return true;
            }
        }
        return false;
    }

    private static int[] bounds(Component c) {
        return new int[]{c.getX(), c.getY(), c.getWidth(), c.getHeight()};
    }

    private static java.util.Map<Component, int[]> places(Form f) {
        java.util.Map<Component, int[]> out = new java.util.IdentityHashMap<Component, int[]>();
        if (f != null) {
            places(f, out);
        }
        return out;
    }

    private static void places(Container c, java.util.Map<Component, int[]> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            out.put(k, bounds(k));
            if (k instanceof Container) {
                places((Container) k, out);
            }
        }
    }

    /// A running layout animation, as `Container.MorphAnimation` keeps it.
    private static final class Morph {
        final Object animation;
        /// What the animation manager runs it as: itself, or what it is a part of.
        final Object within;
        final Container of;
        final java.util.List<Component> parts = new java.util.ArrayList<Component>();
        final com.codename1.ui.animations.Motion[][] motions;

        Morph(Object animation, Object within) {
            this.animation = animation;
            this.within = within;
            of = (Container) field(animation, "thisContainer");
            motions = (com.codename1.ui.animations.Motion[][]) field(animation, "motions");
            java.util.List<?> some = (java.util.List<?>) field(animation, "animatedComponents");
            for (int i = 0; motions != null && i < motions[0].length; i++) {
                parts.add(some != null ? i < some.size() ? (Component) some.get(i) : null
                        : of != null && i < of.getComponentCount() ? of.getComponentAt(i) : null);
            }
        }

        boolean isOver() {
            return Boolean.TRUE.equals(field(animation, "finished"));
        }

        int[] at(int i) {
            int[] b = new int[4];
            for (int m = 0; m < 4; m++) {
                b[m] = motions[m][i].getValue();
            }
            return b;
        }

        int[] end(int i, boolean source) {
            int[] b = new int[4];
            for (int m = 0; m < 4; m++) {
                b[m] = source ? motions[m][i].getSourceValue() : motions[m][i].getDestinationValue();
            }
            return b;
        }

        /// Nothing it takes anywhere, and nothing it fades.
        boolean isStill() {
            for (int i = 0; i < parts.size(); i++) {
                if (isFar(end(i, true), end(i, false), 0)) {
                    return false;
                }
            }
            com.codename1.ui.animations.Motion[] fade =
                    (com.codename1.ui.animations.Motion[]) field(animation, "opacity");
            for (int i = 0; fade != null && i < fade.length; i++) {
                if (fade[i] != null && fade[i].getSourceValue() != fade[i].getDestinationValue()) {
                    return false;
                }
            }
            return !parts.isEmpty();
        }
    }
}
