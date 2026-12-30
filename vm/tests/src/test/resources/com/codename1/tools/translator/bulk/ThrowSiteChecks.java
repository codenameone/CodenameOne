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

import java.io.PrintWriter;
import java.io.StringWriter;

/// Where a throwable was thrown, read after the throw has unwound. Every report of an
/// exception reads its trace later than the throw -- `Log.e` from the catch of the EDT's
/// loop, a crash report from a handler -- so a trace has to name the method that threw,
/// not the one reading it. Only method names are printed: ParparVM writes class names in
/// their C form.
public final class ThrowSiteChecks {
    private static final class Holder {
        String name = "set";
    }

    private ThrowSiteChecks() {
    }

    // named methods rather than lambdas, so the frame has the same name on both VMs
    static void throwsHere(int depth) {
        if (depth > 0) {
            throwsHere(depth - 1);
            return;
        }
        throw new IllegalStateException("here");
    }

    static String readsFieldOfNull(Holder h, int pad) {
        String prefix = pad > 0 ? "x" : "";
        return prefix + h.name.length();
    }

    static int lengthOfNull(int[] a, int pad) {
        int extra = pad > 0 ? 1 : 0;
        return a.length + extra;
    }

    static Throwable caught(int which) {
        try {
            if (which == 0) {
                throwsHere(2);
            } else if (which == 1) {
                readsFieldOfNull(null, which);
            } else {
                lengthOfNull(null, which);
            }
        } catch (RuntimeException ex) {
            return ex;
        }
        return null;
    }

    // the trace text, read a few calls deeper than the catch: the shape Log.e has
    static String readLater(Throwable t, int depth) {
        if (depth > 0) {
            return readLater(t, depth - 1);
        }
        StringWriter w = new StringWriter();
        t.printStackTrace(new PrintWriter(w, true));
        return w.toString();
    }

    private static void report(Throwable t, String thrower) {
        // the text first: on a VM that renders the trace when it is first read, that is
        // where it gets rendered
        String text = readLater(t, 3);
        StackTraceElement[] s = t.getStackTrace();
        Bulk.p("type", t.getClass().getName());
        Bulk.p("first", s.length == 0 ? "none" : s[0].getMethodName());
        Bulk.p("namesThrower", text.indexOf(thrower) >= 0);
        Bulk.p("namesReader", text.indexOf("readLater") >= 0);
        Bulk.p("arrayNamesThrower", s.length > 0 && thrower.equals(s[0].getMethodName()));
    }

    // An exception the VM raises -- a null dereference -- in a method ParparVM translates
    // without a frame has no entry for that method: a frameless method pushes nothing on
    // the call stack, and only an explicit throw records the method it is in. What still
    // has to hold is that the trace never shows where it was read.
    private static void reportRaised(Throwable t) {
        String text = readLater(t, 3);
        Bulk.p("type", t.getClass().getName());
        Bulk.p("namesReader", text.indexOf("readLater") >= 0);
        Bulk.p("same", text.equals(readLater(t, 6)));
    }

    /// Runs the group.
    public static void run() {
        Bulk.check("ThrowSite.anExplicitThrowNamesItsThrower", () -> report(caught(0), "throwsHere"));
        Bulk.check("ThrowSite.aNullFieldReadIsNotPlacedWhereItIsRead", () -> reportRaised(caught(1)));
        Bulk.check("ThrowSite.aNullArrayIsNotPlacedWhereItIsRead", () -> reportRaised(caught(2)));
        Bulk.check("ThrowSite.aTraceReadTwiceIsTheSame", () -> {
            Throwable t = caught(0);
            String first = readLater(t, 1);
            Bulk.p("same", first.equals(readLater(t, 5)));
        });
    }
}
