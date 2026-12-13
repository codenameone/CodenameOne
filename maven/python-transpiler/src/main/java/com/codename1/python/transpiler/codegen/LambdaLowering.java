/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler.codegen;

import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.ast.Node.AnnAssign;
import com.codename1.python.transpiler.ast.Node.Assign;
import com.codename1.python.transpiler.ast.Node.AugAssign;
import com.codename1.python.transpiler.ast.Node.Call;
import com.codename1.python.transpiler.ast.Node.ClassDef;
import com.codename1.python.transpiler.ast.Node.ExceptHandler;
import com.codename1.python.transpiler.ast.Node.Expr;
import com.codename1.python.transpiler.ast.Node.ExprStmt;
import com.codename1.python.transpiler.ast.Node.For;
import com.codename1.python.transpiler.ast.Node.FunctionDef;
import com.codename1.python.transpiler.ast.Node.If;
import com.codename1.python.transpiler.ast.Node.Lambda;
import com.codename1.python.transpiler.ast.Node.Match;
import com.codename1.python.transpiler.ast.Node.MatchCase;
import com.codename1.python.transpiler.ast.Node.Name;
import com.codename1.python.transpiler.ast.Node.Return;
import com.codename1.python.transpiler.ast.Node.Stmt;
import com.codename1.python.transpiler.ast.Node.Try;
import com.codename1.python.transpiler.ast.Node.While;
import com.codename1.python.transpiler.ast.Node.With;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// A lambda handed straight to a call inside a function body becomes a
/// local `def` written just before the statement: `v.for_each(lambda m:
/// draw(grid, m))` is `def lambda__cn1lambda_1(m): return draw(grid, m)`
/// and `v.for_each(lambda__cn1lambda_1)`. The typed emitter compiles a
/// nested def to a typed body and may reuse it per call (TypedEmit
/// #reusable); a lambda stayed a generic function, and every value it
/// passed on was read as any object -- CD's motions through its voxel map.
///
/// Nothing can tell: making a function object has no effect but the
/// object, and a lambda with no defaults evaluates nothing when made; both
/// close over the same scope the same way. The copy shows `<lambda>` as
/// its name (SiteCloneLowering#shownName). Left alone: a lambda with
/// defaults, inside a comprehension or another lambda (its names are not
/// the function's), in a statement that is not a simple one, and every
/// lambda of a function that asks for its own locals.
public final class LambdaLowering {
    /// The prefix of a lowered lambda's name.
    static final String PREFIX = "lambda__cn1lambda_";

    private LambdaLowering() {
    }

    /// Rewrites every module of `trees` in place.
    public static void rewrite(Map<String, Node.Module> trees) {
        int[] n = {0};
        for (Node.Module m : trees.values()) {
            for (Stmt s : m.body) {
                top(s, n);
            }
        }
    }

    private static void top(Stmt s, int[] n) {
        if (s instanceof FunctionDef) {
            function((FunctionDef) s, n);
        } else if (s instanceof ClassDef) {
            for (Stmt x : ((ClassDef) s).body) {
                top(x, n);
            }
        }
    }

    private static void function(FunctionDef f, int[] n) {
        boolean[] intro = {false};
        introspects(f, intro);
        if (!intro[0]) {
            block(f.body, n);
        } else {
            nested(f.body, n);
        }
    }

    private static void introspects(Object o, boolean[] found) {
        if (o instanceof Name) {
            String id = ((Name) o).id;
            if ("locals".equals(id) || "vars".equals(id) || "eval".equals(id) || "exec".equals(id)) {
                found[0] = true;
            }
        }
        Infer.children(o, x -> introspects(x, found));
    }

    /// The functions nested in `body`, lowered by themselves.
    private static void nested(List<Stmt> body, int[] n) {
        for (Stmt s : body) {
            if (s instanceof FunctionDef) {
                function((FunctionDef) s, n);
            } else if (s instanceof ClassDef) {
                top(s, n);
            } else {
                for (List<Stmt> b : blocks(s)) {
                    nested(b, n);
                }
            }
        }
    }

    private static void block(List<Stmt> body, int[] n) {
        for (int i = 0; i < body.size(); i++) {
            Stmt s = body.get(i);
            if (s instanceof FunctionDef) {
                function((FunctionDef) s, n);
                continue;
            }
            if (s instanceof ClassDef) {
                top(s, n);
                continue;
            }
            for (List<Stmt> b : blocks(s)) {
                block(b, n);
            }
            Expr e = simpleValue(s);
            if (e == null) {
                continue;
            }
            List<Stmt> defs = new ArrayList<Stmt>();
            calls(e, defs, n);
            body.addAll(i, defs);
            i += defs.size();
        }
    }

    /// The expression a simple statement evaluates, or null.
    private static Expr simpleValue(Stmt s) {
        if (s instanceof ExprStmt) {
            return ((ExprStmt) s).value;
        }
        if (s instanceof Assign) {
            return ((Assign) s).value;
        }
        if (s instanceof AugAssign) {
            return ((AugAssign) s).value;
        }
        if (s instanceof AnnAssign) {
            return ((AnnAssign) s).value;
        }
        if (s instanceof Return) {
            return ((Return) s).value;
        }
        return null;
    }

    private static List<List<Stmt>> blocks(Stmt s) {
        List<List<Stmt>> r = new ArrayList<List<Stmt>>();
        if (s instanceof If) {
            r.add(((If) s).body);
            r.add(((If) s).orelse);
        } else if (s instanceof While) {
            r.add(((While) s).body);
            r.add(((While) s).orelse);
        } else if (s instanceof For) {
            r.add(((For) s).body);
            r.add(((For) s).orelse);
        } else if (s instanceof With) {
            r.add(((With) s).body);
        } else if (s instanceof Try) {
            Try t = (Try) s;
            r.add(t.body);
            for (ExceptHandler h : t.handlers) {
                r.add(h.body);
            }
            r.add(t.orelse);
            r.add(t.finalbody);
        } else if (s instanceof Match) {
            for (MatchCase c : ((Match) s).cases) {
                r.add(c.body);
            }
        }
        return r;
    }

    /// Lowers each lambda argument of the calls in `e`, not looking inside
    /// a lambda or a comprehension.
    private static void calls(Object e, List<Stmt> defs, int[] n) {
        if (e == null || e instanceof Lambda || e instanceof Node.Comp) {
            return;
        }
        if (e instanceof Call) {
            Call c = (Call) e;
            calls(c.func, defs, n);
            for (int i = 0; i < c.args.size(); i++) {
                Expr a = c.args.get(i);
                if (a instanceof Lambda && plainLambda((Lambda) a)) {
                    Lambda l = (Lambda) a;
                    String name = PREFIX + ++n[0];
                    List<Stmt> body = new ArrayList<Stmt>();
                    Return r = new Return(l.body);
                    r.line = l.body.line;
                    r.col = l.body.col;
                    body.add(r);
                    FunctionDef d = new FunctionDef(name, l.args, body, new ArrayList<Expr>(), null, false);
                    d.line = l.line;
                    d.col = l.col;
                    defs.add(d);
                    Name ref = new Name(name);
                    ref.line = l.line;
                    ref.col = l.col;
                    c.args.set(i, ref);
                } else {
                    calls(a, defs, n);
                }
            }
            for (Node.Keyword k : c.keywords) {
                calls(k.value, defs, n);
            }
            return;
        }
        Infer.children(e, x -> calls(x, defs, n));
    }

    private static boolean plainLambda(Lambda l) {
        boolean[] bad = {false};
        Infer.children(l.body, x -> yields(x, bad));
        return l.args.defaults.isEmpty() && l.args.kwDefaults.stream().allMatch(x -> x == null) && !bad[0];
    }

    private static void yields(Object o, boolean[] bad) {
        if (o instanceof Node.Yield || o instanceof Node.Await
                || o instanceof Node.NamedExpr) {
            bad[0] = true;
        }
        Infer.children(o, x -> yields(x, bad));
    }
}
