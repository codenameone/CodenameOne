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

import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.collab.SharedMap;
import com.codename1.collab.SharedText;
import com.codename1.script.ScriptEngine;
import com.codename1.script.ScriptException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/// com.codename1.collab and com.codename1.script, the office suite's core
/// engines: both are pure Java over the device class library, so every outcome
/// must be the same on HotSpot and on ParparVM.
public final class OfficeCoreChecks {
    private OfficeCoreChecks() {
    }

    private static void exchange(CollabDocument from, CollabDocument to) {
        // through the wire format, as a relay would
        to.receiveAll(OpCodec.decodeAll(OpCodec.encodeAll(from.getLog())));
    }

    public static void run() {
        Bulk.check("OfficeCore.concurrentTextConverges", () -> {
            CollabDocument a = new CollabDocument("a");
            CollabDocument b = new CollabDocument("b");
            a.getText("t").insert(0, "hello");
            exchange(a, b);
            a.getText("t").insert(5, " world");
            b.getText("t").insert(0, ">> ");
            b.getText("t").remove(3, 1);
            exchange(a, b);
            exchange(b, a);
            Bulk.p("a", a.getText("t").toString());
            Bulk.p("b", b.getText("t").toString());
            Bulk.p("same", a.getText("t").toString().equals(b.getText("t").toString()));
        });
        Bulk.check("OfficeCore.randomEditsConverge", () -> {
            Random r = new Random(7);
            CollabDocument[] d = {new CollabDocument("x"), new CollabDocument("y"), new CollabDocument("z")};
            for (int round = 0; round < 20; round++) {
                for (CollabDocument doc : d) {
                    SharedText t = doc.getText("t");
                    if (t.length() > 0 && r.nextInt(3) == 0) {
                        t.remove(r.nextInt(t.length()), 1);
                    } else {
                        t.insert(r.nextInt(t.length() + 1), String.valueOf((char) ('a' + r.nextInt(26))));
                    }
                    doc.getMap("m").put("k" + r.nextInt(4), "v" + round);
                }
                if (round % 5 == 4) {
                    for (CollabDocument p : d) {
                        for (CollabDocument q : d) {
                            if (p != q) {
                                exchange(p, q);
                            }
                        }
                    }
                }
            }
            for (CollabDocument doc : d) {
                SharedMap m = doc.getMap("m");
                Bulk.p(doc.getText("t").toString().length() + ":" + doc.getText("t"), m.keys().size() + " " + m.get("k0"));
            }
        });
        Bulk.check("OfficeCore.undoIsPerReplica", () -> {
            CollabDocument a = new CollabDocument("a");
            CollabDocument b = new CollabDocument("b");
            a.getText("t").insert(0, "abc");
            exchange(a, b);
            b.getText("t").insert(3, "XYZ");
            exchange(b, a);
            a.getText("t").insert(0, "1");
            a.undo();
            Bulk.p("afterUndo", a.getText("t").toString());
            a.redo();
            Bulk.p("afterRedo", a.getText("t").toString());
        });
        Bulk.check("OfficeCore.opCodecRoundTrips", () -> {
            CollabDocument a = new CollabDocument("r1");
            a.getText("t").insert(0, "line\nwith \"quotes\" and \\ back");
            a.getMap("m").put("key", "va|ue\n2");
            List<Op> log = a.getLog();
            String text = OpCodec.encodeAll(log);
            List<Op> back = OpCodec.decodeAll(text);
            Bulk.p("count", back.size() == log.size());
            Bulk.p("same", OpCodec.encodeAll(back).equals(text));
            Bulk.p("version", OpCodec.encodeVersion(a.getVersion()));
        });
        Bulk.check("OfficeCore.snapshotRoundTrips", () -> {
            CollabDocument a = new CollabDocument("s1");
            a.getText("t").insert(0, "snap\tshot~");
            a.getText("t").remove(0, 2);
            a.getMap("m").put("k", "v");
            a.getMap("m").remove("k");
            String snap = a.snapshot();
            CollabDocument b = CollabDocument.fromSnapshot("s2", snap);
            Bulk.p("snapshot", snap);
            Bulk.p("same", b.snapshot().equals(snap));
            Bulk.p("text", b.getText("t").toString());
        });
        Bulk.check("OfficeCore.snapshotMergesWithOps", () -> {
            CollabDocument a = new CollabDocument("a");
            CollabDocument b = new CollabDocument("b");
            a.getText("t").insert(0, "abc");
            exchange(a, b);
            a.getText("t").remove(1, 1);
            String snap = a.snapshot();
            b.getText("t").insert(2, "X");
            CollabDocument c = CollabDocument.fromSnapshot("c", snap);
            c.receiveAll(b.getLog());
            c.mergeSnapshot(snap);
            exchange(b, a);
            Bulk.p("c", c.getText("t").toString());
            Bulk.p("a", a.getText("t").toString());
            Bulk.p("equal", a.snapshot().equals(c.snapshot()));
        });
        Bulk.check("OfficeCore.javascript", () -> {
            ScriptEngine js = ScriptEngine.javascript();
            Bulk.p("arith", js.eval("var x = 0; for (var i = 1; i <= 100; i++) { x += i * 0.5; } x"));
            Bulk.p("string", js.eval("['b','a','c'].sort().join('-') + 'x'.repeat(3)"));
            Bulk.p("closure", js.eval("function mk(n){ return function(m){ return n*m; }; } mk(6)(7)"));
            Bulk.p("json", js.eval("JSON.stringify({a:[1,2,{b:null}],s:'q\"'})"));
            Bulk.p("intdiv", js.eval("7 / 2 + ',' + (7 % 3) + ',' + Math.floor(-3.5)"));
            final List<String> out = new ArrayList<String>();
            js.setOutput((s, partial) -> out.add(s + (partial ? "~" : "")));
            js.eval("console.log('hi', 1+1)");
            Bulk.p("out", out);
            js.setMaxSteps(1000);
            try {
                js.eval("while (true) {}");
                Bulk.p("limit", "ran");
            } catch (ScriptException e) {
                // nothing wider: another exception is a failure Bulk.check has to report
                Bulk.p("limit", e.getMessage());
            }
        });
        Bulk.check("OfficeCore.python", () -> {
            ScriptEngine py = ScriptEngine.python();
            Bulk.p("arith", py.eval("sum([i * i for i in range(10)])"));
            py.eval("def fib(n):\n    a, b = 0, 1\n    for _ in range(n):\n        a, b = b, a + b\n    return a\n");
            Bulk.p("fib", py.call("fib", Integer.valueOf(30)));
            Bulk.p("str", py.eval("', '.join(sorted(['pear', 'apple'])).upper()"));
            Bulk.p("dict", py.eval("len({'a': 1, 'b': 2})"));
            Bulk.p("floordiv", py.eval("str(7 // 2) + ',' + str(-7 // 2) + ',' + str(-7 % 3)"));
        });
    }
}
