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
package com.codename1.tools.javac;

import com.codename1.tools.codemodel.FlowNode;
import com.codename1.tools.codemodel.OutlineSink;

import java.util.ArrayList;
import java.util.List;

/// The code model's window into the in-tree Java parser, whose trees are package
/// private: it parses one file (parse only, no attribution, so a file whose
/// dependencies are absent still outlines) and reports its declarations and calls to
/// an `OutlineSink`, or builds one method's flow chart.
///
/// It lives in the parser's package on purpose. A change to the tree classes then
/// fails this module's compile rather than producing an empty model.
public final class SourceOutliner {
    private static final int LABEL_MAX = 80;

    private final Source source;
    private final Tree.CompilationUnit unit;

    private SourceOutliner(Source source, Tree.CompilationUnit unit) {
        this.source = source;
        this.unit = unit;
    }

    /// Parses `text`. Returns null when the parser gave up on the file entirely;
    /// a file with syntax errors otherwise yields what could be recovered.
    private static SourceOutliner parse(String fileName, String text) {
        Source src = new Source(fileName, text);
        try {
            Tree.CompilationUnit cu = new JavaSourceParser(src, new Log()).parseCompilationUnit();
            return cu == null ? null : new SourceOutliner(src, cu);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /// Outlines `text` into `sink`; false when the file could not be parsed at all.
    public static boolean outline(String fileName, String text, OutlineSink sink) {
        SourceOutliner o = parse(fileName, text);
        if (o == null) {
            return false;
        }
        sink.packageName(o.unit.packageName == null ? "" : o.unit.packageName);
        for (Tree.Import imp : o.unit.imports) {
            if (!imp.implicit) {
                sink.importDecl(imp.name, imp.isStatic, imp.onDemand);
            }
        }
        for (Tree.ClassDecl c : o.unit.types) {
            o.type(c, sink);
        }
        return true;
    }

    /// The flow chart of the method or constructor declared on `line` (the line of its
    /// name), or null when no method is declared there.
    public static FlowNode flow(String fileName, String text, int line) {
        SourceOutliner o = parse(fileName, text);
        if (o == null) {
            return null;
        }
        for (Tree.ClassDecl c : o.unit.types) {
            Tree.MethodDecl m = o.findMethod(c, line);
            if (m != null) {
                FlowNode root = new FlowNode("method", o.lineText(m.pos), o.line(m.pos));
                if (m.body != null) {
                    o.flowStatements(m.body.stats, root.addBranch("body"));
                }
                return root;
            }
        }
        return null;
    }

    /// The flow charts of the methods declared on each of `lines`, parsing the file once;
    /// an entry is null where no method is declared, and every entry is when the file
    /// does not parse.
    public static FlowNode[] flows(String fileName, String text, int[] lines) {
        FlowNode[] out = new FlowNode[lines.length];
        SourceOutliner o = parse(fileName, text);
        if (o == null) {
            return out;
        }
        for (int i = 0; i < lines.length; i++) {
            for (Tree.ClassDecl c : o.unit.types) {
                Tree.MethodDecl m = o.findMethod(c, lines[i]);
                if (m != null) {
                    FlowNode root = new FlowNode("method", o.lineText(m.pos), o.line(m.pos));
                    if (m.body != null) {
                        o.flowStatements(m.body.stats, root.addBranch("body"));
                    }
                    out[i] = root;
                    break;
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ outline

    private int line(int pos) {
        return source.line(pos);
    }

    private void type(Tree.ClassDecl c, OutlineSink sink) {
        List<String> impl = new ArrayList<String>();
        for (Tree t : c.implementing) {
            String n = typeName(t);
            if (n != null) {
                impl.add(n);
            }
        }
        int flags = c.mods == null ? 0 : c.mods.flags;
        int start = line(c.pos);
        sink.beginType(c.name, kindName(c.kind), flags, start, line(blockEnd(c.pos)),
                typeName(c.extending), impl);
        for (Tree.VarDef rc : c.recordComponents) {
            sink.field(rc.name, typeName(rc.vartype), JavaSourceParser.ACC_PRIVATE | JavaSourceParser.ACC_FINAL,
                    line(rc.pos));
        }
        List<Tree> initializers = new ArrayList<Tree>();
        for (Tree m : c.members) {
            if (m instanceof Tree.ClassDecl) {
                type((Tree.ClassDecl) m, sink);
            } else if (m instanceof Tree.MethodDecl) {
                method((Tree.MethodDecl) m, sink);
            } else if (m instanceof Tree.VarDef) {
                Tree.VarDef v = (Tree.VarDef) m;
                sink.field(v.name, typeName(v.vartype), v.mods == null ? 0 : v.mods.flags, line(v.pos));
                if (v.init != null) {
                    initializers.add(v.init);
                }
            } else if (m instanceof Tree.Block) {
                initializers.add(m);
            }
        }
        if (!initializers.isEmpty()) {
            // Field initializers and initializer blocks: the type's own calls, reported
            // outside any method so the model can attribute them to the type.
            Calls calls = new Calls(sink);
            calls.scan(initializers);
        }
        sink.endType();
    }

    private void method(Tree.MethodDecl m, OutlineSink sink) {
        List<String> types = new ArrayList<String>();
        List<String> names = new ArrayList<String>();
        for (Tree.VarDef p : m.params) {
            types.add(typeName(p.vartype));
            names.add(p.name);
        }
        String name = m.returnType == null ? "<init>" : m.name;
        int start = line(m.pos);
        int end = m.body == null ? start : line(m.body.endPos);
        sink.beginMethod(name, m.returnType == null ? null : typeName(m.returnType), types, names,
                m.mods == null ? 0 : m.mods.flags, start, end);
        for (int i = 0; i < types.size(); i++) {
            sink.local(names.get(i), types.get(i));
        }
        Calls calls = new Calls(sink);
        if (m.body != null) {
            calls.scan(m.body);
        }
        sink.endMethod(calls.complexity);
    }

    private static String kindName(Tree.ClassKind k) {
        switch (k) {
            case INTERFACE:
                return "interface";
            case ENUM:
                return "enum";
            case RECORD:
                return "record";
            case ANNOTATION:
                return "annotation";
            default:
                return "class";
        }
    }

    /// A type tree as a name: generics and array brackets dropped, a primitive by its
    /// keyword, null when there is no type (`var`, an implicit lambda parameter).
    static String typeName(Tree t) {
        if (t == null) {
            return null;
        }
        if (t instanceof Tree.Ident) {
            return ((Tree.Ident) t).name;
        }
        if (t instanceof Tree.Select) {
            Tree.Select s = (Tree.Select) t;
            String head = typeName(s.selected);
            return head == null ? s.name : head + "." + s.name;
        }
        if (t instanceof Tree.TypeApply) {
            return typeName(((Tree.TypeApply) t).clazz);
        }
        if (t instanceof Tree.ArrayTypeTree) {
            String e = typeName(((Tree.ArrayTypeTree) t).elem);
            return e == null ? null : e + "[]";
        }
        if (t instanceof Tree.PrimitiveTypeTree) {
            Token.Kind k = ((Tree.PrimitiveTypeTree) t).tag;
            return k == null ? null : primitiveName(k.name());
        }
        return null;
    }

    private static String primitiveName(String kind) {
        // Token kinds are the keywords in upper case (INT, BOOLEAN, VOID). Folded by
        // hand: a keyword is ASCII and String.toLowerCase is locale sensitive.
        StringBuilder sb = new StringBuilder(kind.length());
        for (int i = 0; i < kind.length(); i++) {
            char c = kind.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return sb.toString();
    }

    /// The offset of the `}` that closes the first block opened after `pos`, skipping
    /// comments, strings and character literals; the end of the text when unmatched.
    private int blockEnd(int pos) {
        String s = source.text;
        int n = s.length();
        int depth = 0;
        int i = Source.real(pos);
        while (i < n) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                while (i < n && s.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int close = s.indexOf("*/", i + 2);
                i = close < 0 ? n : close + 2;
                continue;
            }
            if (c == '"' || c == '\'') {
                i = skipLiteral(s, i);
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return Math.max(0, n - 1);
    }

    private static int skipLiteral(String s, int start) {
        int n = s.length();
        char q = s.charAt(start);
        if (q == '"' && s.startsWith("\"\"\"", start)) {
            int close = s.indexOf("\"\"\"", start + 3);
            return close < 0 ? n : close + 3;
        }
        int i = start + 1;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == q || c == '\n') {
                return i + 1;
            }
            i++;
        }
        return n;
    }

    /// Collects a body's calls, locals and decision points.
    private final class Calls extends TreeScanner {
        private final OutlineSink sink;
        int complexity = 1;

        Calls(OutlineSink sink) {
            this.sink = sink;
        }

        @Override
        void scan(Tree t) {
            if (t == null) {
                return;
            }
            if (t instanceof Tree.MethodCall) {
                Tree.MethodCall c = (Tree.MethodCall) t;
                String receiver;
                if (c.receiver == null) {
                    receiver = null;
                } else if (c.superCall) {
                    receiver = "super";
                } else {
                    receiver = receiverName(c.receiver);
                }
                sink.call(receiver, receiver != null && receiver.indexOf('(') >= 0, c.name, c.args.size(),
                        line(c.pos));
            } else if (t instanceof Tree.NewClass) {
                Tree.NewClass n = (Tree.NewClass) t;
                String tn = typeName(n.clazz);
                if (tn != null) {
                    sink.instantiation(tn, n.args.size(), line(n.pos));
                }
                // An anonymous class's methods are this method's behaviour: scan them in place.
            } else if (t instanceof Tree.VarDef) {
                Tree.VarDef v = (Tree.VarDef) t;
                if (v.vartype != null) {
                    sink.local(v.name, typeName(v.vartype));
                }
            } else if (t instanceof Tree.ForEach) {
                Tree.ForEach f = (Tree.ForEach) t;
                complexity++;
                if (f.var != null && f.var.vartype != null) {
                    sink.local(f.var.name, typeName(f.var.vartype));
                }
            } else if (t instanceof Tree.Catch) {
                Tree.Catch c = (Tree.Catch) t;
                if (c.param != null && c.param.vartype != null) {
                    sink.local(c.param.name, typeName(c.param.vartype));
                }
            } else if (t instanceof Tree.Try) {
                complexity += ((Tree.Try) t).catches.size();
                for (Tree.Catch c : ((Tree.Try) t).catches) {
                    scan(c);
                }
            } else if (t instanceof Tree.BindingPattern) {
                Tree.VarDef v = ((Tree.BindingPattern) t).var;
                if (v != null && v.vartype != null) {
                    sink.local(v.name, typeName(v.vartype));
                }
            } else if (t instanceof Tree.If || t instanceof Tree.WhileLoop || t instanceof Tree.DoLoop
                    || t instanceof Tree.ForLoop || t instanceof Tree.Conditional) {
                complexity++;
            } else if (t instanceof Tree.Case) {
                if (!((Tree.Case) t).isDefault) {
                    complexity++;
                }
            } else if (t instanceof Tree.Switch) {
                for (Tree.Case c : ((Tree.Switch) t).cases) {
                    scan(c);
                }
            } else if (t instanceof Tree.Binary) {
                Token.Kind op = ((Tree.Binary) t).op;
                if (op == Token.Kind.AMPAMP || op == Token.Kind.BARBAR) {
                    complexity++;
                }
            }
            super.scan(t);
        }
    }

    /// A receiver expression as a chain the model can type step by step: `this`, an
    /// identifier, a dotted name (`a.b.c`), a call in the chain written `name()`
    /// (`Display.getInstance()`), `new T` or a cast `(T)`; `?` for anything else.
    private static String receiverName(Tree t) {
        if (t == null) {
            return "?";
        }
        if (t instanceof Tree.Parens) {
            return receiverName(((Tree.Parens) t).expr);
        }
        if (t instanceof Tree.Ident) {
            return ((Tree.Ident) t).name;
        }
        if (t instanceof Tree.Select) {
            Tree.Select s = (Tree.Select) t;
            String left = receiverName(s.selected);
            return "?".equals(left) ? "?" : left + "." + s.name;
        }
        if (t instanceof Tree.MethodCall) {
            Tree.MethodCall c = (Tree.MethodCall) t;
            if (c.receiver == null) {
                return c.name + "()";
            }
            String left = c.superCall ? "super" : receiverName(c.receiver);
            return "?".equals(left) ? "?" : left + "." + c.name + "()";
        }
        if (t instanceof Tree.NewClass) {
            String n = typeName(((Tree.NewClass) t).clazz);
            return n == null ? "?" : "new " + n;
        }
        if (t instanceof Tree.Cast) {
            String n = typeName(((Tree.Cast) t).clazz);
            return n == null ? "?" : "(" + n + ")";
        }
        return "?";
    }

    // ------------------------------------------------------------------ flow

    private Tree.MethodDecl findMethod(Tree.ClassDecl c, int targetLine) {
        for (Tree m : c.members) {
            if (m instanceof Tree.MethodDecl && line(m.pos) == targetLine) {
                return (Tree.MethodDecl) m;
            }
            if (m instanceof Tree.ClassDecl) {
                Tree.MethodDecl inner = findMethod((Tree.ClassDecl) m, targetLine);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    private String lineText(int pos) {
        String s = source.text;
        int p = Math.min(Math.max(0, Source.real(pos)), s.length());
        int start = s.lastIndexOf('\n', p - 1) + 1;
        int end = s.indexOf('\n', p);
        if (end < 0) {
            end = s.length();
        }
        String t = s.substring(start, end).trim();
        if (t.endsWith("{")) {
            t = t.substring(0, t.length() - 1).trim();
        }
        return t.length() > LABEL_MAX ? t.substring(0, LABEL_MAX - 3) + "..." : t;
    }

    private void flowStatements(List<Tree> stats, List<FlowNode> out) {
        if (stats == null) {
            return;
        }
        for (Tree s : stats) {
            flowStatement(s, out);
        }
    }

    private void flowBody(Tree body, List<FlowNode> out) {
        if (body instanceof Tree.Block) {
            flowStatements(((Tree.Block) body).stats, out);
        } else if (body != null) {
            flowStatement(body, out);
        }
    }

    private void flowStatement(Tree s, List<FlowNode> out) {
        int ln = line(s.pos);
        if (s instanceof Tree.Block) {
            flowStatements(((Tree.Block) s).stats, out);
        } else if (s instanceof Tree.If) {
            Tree.If i = (Tree.If) s;
            FlowNode n = new FlowNode("if", lineText(s.pos), ln);
            flowBody(i.thenPart, n.addBranch("yes"));
            List<FlowNode> no = n.addBranch("no");
            if (i.elsePart != null) {
                flowBody(i.elsePart, no);
            }
            out.add(n);
        } else if (s instanceof Tree.WhileLoop || s instanceof Tree.DoLoop || s instanceof Tree.ForLoop
                || s instanceof Tree.ForEach) {
            FlowNode n = new FlowNode("loop", lineText(s.pos), ln);
            Tree body;
            if (s instanceof Tree.WhileLoop) {
                body = ((Tree.WhileLoop) s).body;
            } else if (s instanceof Tree.DoLoop) {
                body = ((Tree.DoLoop) s).body;
            } else if (s instanceof Tree.ForLoop) {
                body = ((Tree.ForLoop) s).body;
            } else {
                body = ((Tree.ForEach) s).body;
            }
            flowBody(body, n.addBranch("body"));
            out.add(n);
        } else if (s instanceof Tree.Labeled) {
            flowStatement(((Tree.Labeled) s).body, out);
        } else if (s instanceof Tree.Switch) {
            Tree.Switch sw = (Tree.Switch) s;
            FlowNode n = new FlowNode("switch", lineText(s.pos), ln);
            for (Tree.Case c : sw.cases) {
                List<FlowNode> b = n.addBranch(c.isDefault ? "default" : lineText(c.pos));
                flowStatements(c.stats, b);
            }
            out.add(n);
        } else if (s instanceof Tree.Try) {
            Tree.Try t = (Tree.Try) s;
            FlowNode n = new FlowNode("try", lineText(s.pos), ln);
            flowBody(t.body, n.addBranch("try"));
            for (Tree.Catch c : t.catches) {
                flowBody(c.body, n.addBranch(lineText(c.pos)));
            }
            if (t.finalizer != null) {
                flowBody(t.finalizer, n.addBranch("finally"));
            }
            out.add(n);
        } else if (s instanceof Tree.Synchronized) {
            FlowNode n = new FlowNode("sync", lineText(s.pos), ln);
            flowBody(((Tree.Synchronized) s).body, n.addBranch("body"));
            out.add(n);
        } else if (s instanceof Tree.Return || s instanceof Tree.Yield) {
            out.add(new FlowNode("return", lineText(s.pos), ln));
        } else if (s instanceof Tree.Throw) {
            out.add(new FlowNode("throw", lineText(s.pos), ln));
        } else if (s instanceof Tree.Break || s instanceof Tree.Continue) {
            out.add(new FlowNode(s instanceof Tree.Break ? "break" : "continue", lineText(s.pos), ln));
        } else if (s instanceof Tree.Empty) {
            return;
        } else if (s instanceof Tree.ClassDecl) {
            out.add(new FlowNode("stmt", lineText(s.pos), ln));
        } else {
            boolean call = s instanceof Tree.ExpressionStatement
                    && ((Tree.ExpressionStatement) s).expr instanceof Tree.MethodCall;
            FlowNode prev = out.isEmpty() ? null : out.get(out.size() - 1);
            // Consecutive plain statements on one line collapse into one box.
            if (prev != null && prev.getLine() == ln && prev.getBranches().isEmpty()) {
                return;
            }
            FlowNode n = new FlowNode(call ? "call" : "stmt", lineText(s.pos), ln);
            callbacks(s, n);
            out.add(n);
        }
    }

    /// Adds a branch to `n` for each block lambda and anonymous class method written inside
    /// statement `s`: callback-style code keeps its logic there, and a chart that stopped at
    /// the statement would show it as a single box.
    private void callbacks(Tree s, final FlowNode n) {
        new TreeScanner() {
            @Override
            void scan(Tree t) {
                if (t instanceof Tree.Lambda) {
                    Tree body = ((Tree.Lambda) t).body;
                    if (body instanceof Tree.Block) {
                        flowStatements(((Tree.Block) body).stats, n.addBranch(lambdaLabel((Tree.Lambda) t)));
                    }
                } else if (t instanceof Tree.NewClass && ((Tree.NewClass) t).body != null) {
                    scan(((Tree.NewClass) t).args);
                    for (Tree m : ((Tree.NewClass) t).body.members) {
                        if (m instanceof Tree.MethodDecl && ((Tree.MethodDecl) m).body != null) {
                            flowStatements(((Tree.MethodDecl) m).body.stats,
                                    n.addBranch(((Tree.MethodDecl) m).name + "()"));
                        }
                    }
                } else {
                    super.scan(t);
                }
            }
        }.scan(s);
    }

    private static String lambdaLabel(Tree.Lambda l) {
        StringBuilder sb = new StringBuilder();
        for (Tree.VarDef p : l.params) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(p.name);
        }
        return sb.length() == 0 ? "() ->" : sb.append(" ->").toString();
    }
}
