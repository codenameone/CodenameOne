/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/// A deterministic UI linter that reads the app's COMPILED classes -- no simulator,
/// no screenshots, a few seconds -- and flags the code patterns that make a Codename
/// One UI look wrong. Every finding names the class, source line and the fix.
///
/// Rules (all decided from the bytecode of each method, lambdas included):
///
///   - `baked-icon`: an icon made by `FontImage.createMaterial`/`createFixed`/`create`
///     handed to `setIcon` (or pressed/rollover/disabled) or to a component
///     constructor. The glyph is painted once with the style of that moment, so it
///     keeps the wrong colour in dark mode, when pressed or disabled and after a
///     theme refresh. Fix: `component.setMaterialIcon(FontImage.MATERIAL_X[, mm])`.
///   - `static-icon`: `FontImage.setMaterialIcon(label, ...)` / `setFontIcon(label,
///     ...)`. Same snapshot, the component is not told to regenerate it. Fix: the
///     INSTANCE method `label.setMaterialIcon(...)`, which re-derives the glyph from
///     the component's current style on every theme/style change.
///   - `long-label`: a `Label` built with sentence-length constant text. A Label is
///     one line and ends in "..." when it does not fit. Fix: `SpanLabel`.
///   - `span-in-row`: a `SpanLabel`/`SpanButton` where a row sizes it by its
///     preferred (unwrapped) width: the EAST/WEST slot of a BorderLayout or any
///     but the last item of `BoxLayout.encloseX*` (it takes the whole row and the
///     other components get 0 px), or `FlowLayout.enclose*` with others (it drops
///     to a row of its own). Fix: CENTER of a BorderLayout, last item of an X box,
///     or a BoxLayout.Y.
///   - `undefined-uiid`: a constant UIID (`setUIID("X")`, the uiid argument of a
///     component constructor) that neither the running theme nor the app's CSS
///     defines -- it silently renders with no style at all. Needs `--theme-uiids`
///     (written by `DumpForm --uiids-out`) and/or `--css`.
///   - `inline-style` (warning): `Style.setFgColor/setBgColor/setBgTransparency/
///     setBorder/setFont/setBgImage` in app code. It bypasses the theme, so dark mode,
///     platform themes and density changes no longer reach that component. Fix: a
///     UIID in theme.css (with a dark rule when it sets colours).
///
/// Usage:
///     java tools/UiLint.java [classes-dir|jar ...] [--theme-uiids FILE] [--css theme.css]
///                            [--accept FILE] [--strict]
///   With no path it reads `common/target/classes` (build first: `mvn -q compile`).
///   `--accept` (default `ui-lint-accepted.txt` when present) lists justified
///   exceptions, one per line: `<rule> <Class or Class#method, * allowed>  # reason`.
///   `--strict` makes warnings fail too.
///
/// Self-contained: parses class files itself, needs no Codename One jars.
/// Exit codes: 0 clean, 1 findings, 2 usage / unreadable input.
public class UiLint {

    // ---------------------------------------------------------------- findings
    static final class Finding implements Comparable<Finding> {
        final String rule, cls, method, file, msg; final int line; final boolean warn;
        Finding(String rule, boolean warn, String cls, String method, String file, int line, String msg) {
            this.rule = rule; this.warn = warn; this.cls = cls; this.method = method;
            this.file = file; this.line = line; this.msg = msg;
        }
        public int compareTo(Finding o) {
            int c = cls.compareTo(o.cls);
            if (c != 0) return c;
            c = Integer.compare(line, o.line);
            return c != 0 ? c : rule.compareTo(o.rule);
        }
        String key() { return rule + "|" + cls + "|" + line + "|" + msg; }
    }

    static final List<Finding> FINDINGS = new ArrayList<>();
    static final Set<String> SEEN = new HashSet<>();
    /// constant UIIDs the code uses, uiid -> first "Class.java:line"
    static final TreeMap<String, String> USED_UIIDS = new TreeMap<>();
    /// class -> superclass, for every class read; methods are interpreted after all are read
    static final Map<String, String> SUPER = new HashMap<>();
    static final List<Interp> PENDING = new ArrayList<>();
    /// layout a Form subclass gives itself in a constructor, for its other methods
    static final Map<String, String> CLASS_LAYOUT = new HashMap<>();

    /// Components that size themselves to the space they are given: a native peer,
    /// or something that scrolls its own content.
    static final Set<String> PEERS = Set.of("com/codename1/ui/BrowserComponent",
            "com/codename1/components/MediaPlayer", "com/codename1/ui/PeerComponent", "com/codename1/googlemaps/MapContainer");
    static final Set<String> SCROLLERS = Set.of("com/codename1/ui/List", "com/codename1/components/InfiniteContainer",
            "com/codename1/ui/table/DataGrid", "com/codename1/ui/CodeEditor",
            "com/codename1/maps/MapComponent");   // lightweight, but it fills what it is given
    static final Set<String> SIZE_SETTERS = Set.of("setPreferredSize", "setPreferredW", "setPreferredH",
            "setSize", "setWidth", "setHeight");
    static final Set<String> STYLE_ATTACH = Set.of("setUnselectedStyle", "setSelectedStyle", "setPressedStyle",
            "setDisabledStyle");

    static boolean reachesCn1(String cls) {
        for (int guard = 0; cls != null && guard < 64; guard++) {
            if (cls.startsWith("com/codename1/")) return true;
            cls = SUPER.get(cls);
        }
        return false;
    }

    static boolean extendsClass(String cls, String ancestor) {
        for (int guard = 0; cls != null && guard < 64; guard++) {
            if (cls.equals(ancestor)) return true;
            cls = SUPER.get(cls);
        }
        return false;
    }

    static final int LONG_LABEL_CHARS = 40;

    public static void main(String[] args) throws Exception {
        List<Path> inputs = new ArrayList<>();
        Path themeUiids = null, accept = null;
        List<Path> css = new ArrayList<>();
        boolean strict = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--theme-uiids": themeUiids = Paths.get(args[++i]); break;
                case "--css": css.add(Paths.get(args[++i])); break;
                case "--accept": accept = Paths.get(args[++i]); break;
                case "--strict": strict = true; break;
                case "-h": case "--help": usage(); return;
                default:
                    if (args[i].startsWith("--")) { usage(); return; }
                    inputs.add(Paths.get(args[i]));
            }
        }
        if (inputs.isEmpty()) inputs.add(Paths.get("common/target/classes"));
        if (accept == null && Files.isRegularFile(Paths.get("ui-lint-accepted.txt"))) {
            accept = Paths.get("ui-lint-accepted.txt");
        }
        if (css.isEmpty() && Files.isRegularFile(Paths.get("common/src/main/css/theme.css"))) {
            css.add(Paths.get("common/src/main/css/theme.css"));
        }

        int classes = 0;
        for (Path in : inputs) {
            if (Files.isDirectory(in)) {
                List<Path> files;
                try (Stream<Path> s = Files.walk(in)) {
                    files = s.filter(p -> p.toString().endsWith(".class")).sorted().toList();
                }
                for (Path p : files) {
                    String rel = in.relativize(p).toString().replace('\\', '/');
                    if (skipped(rel)) continue;
                    scan(Files.readAllBytes(p));
                    classes++;
                }
            } else if (Files.isRegularFile(in) && (in.toString().endsWith(".jar") || in.toString().endsWith(".zip"))) {
                try (ZipInputStream z = new ZipInputStream(Files.newInputStream(in))) {
                    for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                        if (!e.getName().endsWith(".class") || skipped(e.getName())) continue;
                        scan(readAll(z));
                        classes++;
                    }
                }
            } else {
                System.err.println("UiLint: no such classes directory or jar: " + in
                        + (in.toString().contains("target") ? "  (build the project first: mvn -q compile)" : ""));
                System.exit(2);
            }
        }

        // The app's CSS alone cannot answer it: the native theme defines Label,
        // Button, Toolbar... and only the running app knows which theme it got.
        for (Interp it : PENDING) it.run();
        List<String[]> accepted;
        try {
            if (themeUiids != null) checkUiids(themeUiids, css);
            accepted = readAccepted(accept);
        } catch (IOException e) {
            System.err.println("UiLint: cannot read " + e.getMessage());
            System.exit(2);
            return;
        }
        List<Finding> report = new ArrayList<>();
        int suppressed = 0;
        for (Finding f : FINDINGS) {
            if (isAccepted(accepted, f)) suppressed++; else report.add(f);
        }
        report.sort(null);
        int errors = 0, warnings = 0;
        for (Finding f : report) {
            if (f.warn) warnings++; else errors++;
            System.out.println((f.warn ? "warning " : "error   ") + f.file + ":" + f.line + "  [" + f.rule + "] "
                    + f.msg + "  (" + simple(f.cls) + "." + f.method + ")");
        }
        if (themeUiids == null && !USED_UIIDS.isEmpty()) {
            System.out.println("note    " + USED_UIIDS.size() + " constant UIIDs used; pass --theme-uiids"
                    + " (from DumpForm --uiids-out) to check that the theme defines them.");
        }
        System.out.println("UiLint: " + classes + " classes, " + errors + " error(s), " + warnings + " warning(s)"
                + (suppressed > 0 ? ", " + suppressed + " accepted" : "") + ".");
        System.exit(errors > 0 || (strict && warnings > 0) ? 1 : 0);
    }

    static void usage() {
        System.err.println("Usage: java UiLint.java [classes-dir|jar ...] [--theme-uiids FILE] [--css theme.css]"
                + " [--accept FILE] [--strict]");
        System.exit(2);
    }

    /// Runtimes the build copies INTO the app's classes (relocated compat layers,
    /// generated registries) are not the app's code.
    static boolean skipped(String rel) {
        return rel.startsWith("com/codename1/androidcompat/") || rel.startsWith("com/codename1/desktopcompat/")
                || rel.startsWith("com/codename1/fxcompat/") || rel.startsWith("com/codename1/unitycompat/")
                || rel.startsWith("com/codename1/generated/") || rel.startsWith("com/codename1/cil/")
                || rel.startsWith("META-INF/") || rel.endsWith("module-info.class");
    }

    // ------------------------------------------------------------ UIID check
    static void checkUiids(Path themeUiids, List<Path> cssFiles) throws IOException {
        Set<String> defined = new HashSet<>();
        if (themeUiids != null) {
            for (String l : Files.readAllLines(themeUiids)) {
                l = l.trim();
                if (!l.isEmpty() && !l.startsWith("#")) defined.add(l);
            }
        }
        for (Path p : cssFiles) defined.addAll(cssSelectors(Files.readString(p)));
        for (var e : USED_UIIDS.entrySet()) {
            String uiid = e.getKey();
            if (defined.contains(uiid)) continue;
            String[] where = e.getValue().split("\t");
            add("undefined-uiid", false, where[0], where[1], where[2], Integer.parseInt(where[3]),
                    "UIID \"" + uiid + "\" is not defined by the theme"
                            + (cssFiles.isEmpty() ? "" : " or theme.css")
                            + " -- it renders unstyled. Use a theme UIID or add a rule for it.");
        }
    }

    /// The UIIDs a CN1 stylesheet defines: every simple selector of every rule,
    /// minus pseudo-classes and the `#Constants` / `@media` blocks.
    static Set<String> cssSelectors(String css) {
        css = css.replaceAll("(?s)/\\*.*?\\*/", "");
        Set<String> out = new HashSet<>();
        int depth = 0;
        StringBuilder sel = new StringBuilder();
        for (int i = 0; i < css.length(); i++) {
            char c = css.charAt(i);
            if (c == '{') {
                String s = sel.toString().trim();
                sel.setLength(0);
                if (!s.startsWith("@")) {
                    for (String part : s.split(",")) {
                        String name = part.trim().split("[\\s:.\\[>+~]")[0];
                        if (!name.isEmpty() && !name.startsWith("#") && !name.equals("*")) out.add(name);
                    }
                    depth++;
                    int d = 1;
                    // skip the declaration block
                    for (i++; i < css.length() && d > 0; i++) {
                        char x = css.charAt(i);
                        if (x == '{') d++; else if (x == '}') d--;
                    }
                    i--;
                }
            } else if (c == '}') {
                sel.setLength(0);
            } else if (c == ';' && sel.toString().trim().startsWith("@")) {
                sel.setLength(0);
            } else {
                sel.append(c);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ accepting
    static List<String[]> readAccepted(Path p) throws IOException {
        List<String[]> out = new ArrayList<>();
        if (p == null) return out;
        for (String l : Files.readAllLines(p)) {
            int hash = l.indexOf('#');
            // a '#' that separates Class#method is not a comment: comments start after whitespace
            int comment = l.indexOf(" #");
            if (comment >= 0) l = l.substring(0, comment);
            else if (hash == 0) continue;
            l = l.trim();
            if (l.isEmpty()) continue;
            String[] parts = l.split("\\s+");
            if (parts.length >= 2) out.add(new String[]{parts[0], parts[1]});
        }
        return out;
    }

    static boolean isAccepted(List<String[]> accepted, Finding f) {
        String dotted = f.cls.replace('/', '.');
        for (String[] a : accepted) {
            if (!a[0].equals(f.rule) && !a[0].equals("*")) continue;
            String target = a[1];
            String clsPat = target, methodPat = null;
            int h = target.indexOf('#');
            if (h >= 0) { clsPat = target.substring(0, h); methodPat = target.substring(h + 1); }
            if (glob(clsPat, dotted) || glob(clsPat, simple(f.cls))) {
                if (methodPat == null || glob(methodPat, f.method)) return true;
            }
        }
        return false;
    }

    static boolean glob(String pat, String s) {
        return s.matches(("\\Q" + pat + "\\E").replace("*", "\\E.*\\Q"));
    }

    static String simple(String cls) {
        String s = cls.substring(cls.lastIndexOf('/') + 1);
        return s;
    }

    static void add(String rule, boolean warn, String cls, String method, String file, int line, String msg) {
        Finding f = new Finding(rule, warn, cls, method, file, line, msg);
        if (SEEN.add(f.key())) FINDINGS.add(f);
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        in.transferTo(b);
        return b.toByteArray();
    }

    // ------------------------------------------------------------ class files
    static final class Pool {
        final int[] tag; final Object[] val; final int[] a, b;
        Pool(int n) { tag = new int[n]; val = new Object[n]; a = new int[n]; b = new int[n]; }
        String utf(int i) { return (String) val[i]; }
        String cls(int i) { return utf(a[i]); }
        /// owner, name, descriptor of a Field/Method/InterfaceMethod ref
        String[] ref(int i) { int nt = b[i]; return new String[]{cls(a[i]), utf(a[nt]), utf(b[nt])}; }
        /// name, descriptor of an InvokeDynamic
        String[] indy(int i) { int nt = b[i]; return new String[]{utf(a[nt]), utf(b[nt])}; }
    }

    static void scan(byte[] bytes) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(bytes));
        if (in.readInt() != 0xCAFEBABE) return;
        in.readUnsignedShort(); in.readUnsignedShort();
        int n = in.readUnsignedShort();
        Pool cp = new Pool(n);
        for (int i = 1; i < n; i++) {
            int t = in.readUnsignedByte();
            cp.tag[i] = t;
            switch (t) {
                case 1: cp.val[i] = in.readUTF(); break;
                case 3: cp.val[i] = in.readInt(); break;
                case 4: cp.val[i] = in.readFloat(); break;
                case 5: cp.val[i] = in.readLong(); i++; break;
                case 6: cp.val[i] = in.readDouble(); i++; break;
                case 7: case 8: case 16: case 19: case 20: cp.a[i] = in.readUnsignedShort(); break;
                case 9: case 10: case 11: case 12: case 17: case 18:
                    cp.a[i] = in.readUnsignedShort(); cp.b[i] = in.readUnsignedShort(); break;
                case 15: cp.a[i] = in.readUnsignedByte(); cp.b[i] = in.readUnsignedShort(); break;
                default: throw new IOException("bad constant pool tag " + t);
            }
        }
        in.readUnsignedShort();
        String cls = cp.cls(in.readUnsignedShort());
        int superIdx = in.readUnsignedShort();
        if (superIdx != 0) SUPER.put(cls, cp.cls(superIdx));
        in.skipBytes(2 * in.readUnsignedShort());
        int fields = in.readUnsignedShort();
        for (int i = 0; i < fields; i++) { in.skipBytes(6); skipAttributes(in); }
        int methods = in.readUnsignedShort();
        List<Object[]> codes = new ArrayList<>();
        for (int i = 0; i < methods; i++) {
            int access = in.readUnsignedShort();
            String name = cp.utf(in.readUnsignedShort());
            String desc = cp.utf(in.readUnsignedShort());
            int ac = in.readUnsignedShort();
            for (int k = 0; k < ac; k++) {
                String an = cp.utf(in.readUnsignedShort());
                int len = in.readInt();
                if (!an.equals("Code")) { in.skipBytes(len); continue; }
                in.readUnsignedShort();
                int maxLocals = in.readUnsignedShort();
                byte[] code = new byte[in.readInt()];
                in.readFully(code);
                in.skipBytes(8 * in.readUnsignedShort());
                int[] lines = new int[code.length];
                Arrays.fill(lines, -1);
                int cac = in.readUnsignedShort();
                for (int c = 0; c < cac; c++) {
                    String can = cp.utf(in.readUnsignedShort());
                    int clen = in.readInt();
                    if (!can.equals("LineNumberTable")) { in.skipBytes(clen); continue; }
                    int ln = in.readUnsignedShort();
                    for (int l = 0; l < ln; l++) {
                        int pc = in.readUnsignedShort(), line = in.readUnsignedShort();
                        if (pc < lines.length) lines[pc] = line;
                    }
                }
                codes.add(new Object[]{name, desc, code, lines, maxLocals, (access & 0x0008) != 0});
            }
        }
        String source = null;
        int cac = in.readUnsignedShort();
        for (int k = 0; k < cac; k++) {
            String an = cp.utf(in.readUnsignedShort());
            int len = in.readInt();
            if (an.equals("SourceFile")) source = cp.utf(in.readUnsignedShort()); else in.skipBytes(len);
        }
        String pkg = cls.lastIndexOf('/') > 0 ? cls.substring(0, cls.lastIndexOf('/') + 1) : "";
        String file = pkg + (source != null ? source : simple(cls) + ".java");
        for (Object[] m : codes) {
            int[] lines = (int[]) m[3];
            int cur = 0;
            for (int i = 0; i < lines.length; i++) { if (lines[i] >= 0) cur = lines[i]; else lines[i] = cur; }
            Interp it = new Interp(cp, cls, file, (String) m[0], (String) m[1], (byte[]) m[2], lines, (Integer) m[4]);
            if (!(Boolean) m[5]) it.store(0, V.self(cls));
            PENDING.add(it);
        }
    }

    static void skipAttributes(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        for (int i = 0; i < n; i++) { in.readUnsignedShort(); in.skipBytes(in.readInt()); }
    }

    // ------------------------------------------------------- abstract values
    /// What the linter knows about one value on the operand stack or in a local.
    static final class V {
        static final V UNKNOWN = new V(null, null, false);
        static final V WIDE = new V(null, null, true);
        final String tag;      // "new:<internal class>", "baked:<method>", or null
        final String str;      // a String / int constant's text
        final boolean wide;    // long/double: two slots for dup2/pop2
        List<V> elements;      // for an array built in this method
        // What the linter knows about a component built or configured in this method.
        // A DUP pushes the same V, so these follow the object, not the stack slot.
        String layout;         // "border", "box", "flow", "flow-scroll" (a Form's default), ...
        boolean scrollY;       // setScrollableY(true) / setScrollable(true) was called on it
        boolean form;          // a Form (its content pane scrolls on Y unless it is a BorderLayout)
        boolean noScroll;      // setScrollable(false) / setScrollableY(false)
        java.util.TreeSet<String> styleCalls;   // Style setters called on a Style built here
        V(String tag, String str, boolean wide) { this.tag = tag; this.str = str; this.wide = wide; }
        boolean mutable() { return this != UNKNOWN && this != WIDE; }
        static V self(String cls) {
            V v = new V("this:" + cls, null, false);
            v.form = extendsClass(cls, "com/codename1/ui/Form");
            v.layout = CLASS_LAYOUT.get(cls);
            return v;
        }
        boolean isNew(String internal) { return tag != null && tag.equals("new:" + internal); }
        boolean baked() { return tag != null && tag.startsWith("baked:"); }
    }

    static final Set<String> WRAP_CLASSES = Set.of("com/codename1/components/SpanLabel",
            "com/codename1/components/SpanButton", "com/codename1/components/SpanMultiButton");

    static final Set<String> ICON_SETTERS = Set.of("setIcon", "setPressedIcon", "setRolloverIcon",
            "setDisabledIcon", "setRolloverPressedIcon");

    static final Set<String> STYLE_SETTERS = Set.of("setFgColor", "setBgColor", "setBgTransparency",
            "setBorder", "setFont", "setBgImage", "setBackgroundType", "setBackgroundGradientStartColor",
            "setBackgroundGradientEndColor");

    /// Constructors whose LAST String argument is a UIID (not hint text etc.).
    static final Set<String> UIID_CTOR_OWNERS = Set.of("com/codename1/ui/Label", "com/codename1/ui/Button",
            "com/codename1/ui/Container", "com/codename1/ui/CheckBox", "com/codename1/ui/RadioButton");

    static final class Interp {
        final Pool cp; final String cls, file, method, desc; final byte[] code; final int[] lines;
        final ArrayList<V> stack = new ArrayList<>();
        final V[] locals;
        /// inline style calls of this method, reported once at the end
        final java.util.TreeSet<String> inlineStyle = new java.util.TreeSet<>();
        int inlineStylePc = -1;

        Interp(Pool cp, String cls, String file, String method, String desc, byte[] code, int[] lines, int maxLocals) {
            this.cp = cp; this.cls = cls; this.file = file; this.method = method; this.desc = desc;
            this.code = code; this.lines = lines;
            this.locals = new V[Math.max(maxLocals, 1) + 1];
            Arrays.fill(locals, V.UNKNOWN);
        }

        V pop() { return stack.isEmpty() ? V.UNKNOWN : stack.remove(stack.size() - 1); }
        void push(V v) { stack.add(v); }
        void pushN(int n) { for (int i = 0; i < n; i++) push(V.UNKNOWN); }
        void popN(int n) { for (int i = 0; i < n; i++) pop(); }
        V local(int i) { return i < locals.length ? locals[i] : V.UNKNOWN; }
        int curPc, joinUntil;
        void store(int i, V v) {
            if (i >= locals.length) return;
            // The walk is linear: a store inside an if/else arm would hide what the
            // other arm (or the fall-through) left there. Before the join, keep a
            // value we know something about rather than overwrite it with nothing.
            V old = locals[i];
            // A tracked layout is not kept: the other arm may have built a different container.
            if (curPc < joinUntil && old.tag != null && v.tag == null && old.mutable() && old.layout == null) return;
            locals[i] = v;
        }
        void branch(int pc) {
            int target = pc + (short) u2(pc + 1);
            if (target > pc) joinUntil = Math.max(joinUntil, target);
        }
        int u1(int pc) { return code[pc] & 0xff; }
        int u2(int pc) { return ((code[pc] & 0xff) << 8) | (code[pc + 1] & 0xff); }
        int s4(int pc) { return ((code[pc] & 0xff) << 24) | ((code[pc + 1] & 0xff) << 16) | ((code[pc + 2] & 0xff) << 8) | (code[pc + 3] & 0xff); }

        void report(String rule, boolean warn, int pc, String msg) {
            add(rule, warn, cls, displayMethod(), file, lines.length > pc ? lines[pc] : 0, msg);
        }

        String displayMethod() {
            // javac names lambdas lambda$enclosing$N; show the enclosing method
            if (method.startsWith("lambda$")) {
                String[] p = method.split("\\$");
                return (p.length > 1 ? p[1] : method) + "(lambda)";
            }
            return method;
        }

        void run() {
            V self = locals[0];
            if (self.tag != null && self.tag.startsWith("this:") && self.layout == null) {
                self.layout = CLASS_LAYOUT.get(cls);
            }
            interpret();
            if (!inlineStyle.isEmpty()) {
                report("inline-style", true, inlineStylePc, "Style." + String.join("/", inlineStyle)
                        + " in code bypasses the theme: dark mode, the native themes and CSS no longer reach these"
                        + " components. Give them a UIID in theme.css (with a dark rule for colours) instead.");
            }
        }

        void interpret() {
            int pc = 0;
            boolean afterJump = false;
            while (pc < code.length) {
                if (afterJump) { stack.clear(); afterJump = false; }
                int op = u1(pc);
                curPc = pc;
                int len = 1;
                switch (op) {
                    case 0: break;
                    case 1: push(V.UNKNOWN); break;
                    case 2: case 3: case 4: case 5: case 6: case 7: case 8:
                        push(new V(null, String.valueOf(op - 3), false)); break;
                    case 9: case 10: case 14: case 15: push(V.WIDE); break;
                    case 11: case 12: case 13: push(V.UNKNOWN); break;
                    case 16: push(new V(null, String.valueOf((byte) code[pc + 1]), false)); len = 2; break;
                    case 17: push(new V(null, String.valueOf((short) u2(pc + 1)), false)); len = 3; break;
                    case 18: ldc(u1(pc + 1)); len = 2; break;
                    case 19: ldc(u2(pc + 1)); len = 3; break;
                    case 20: push(V.WIDE); len = 3; break;
                    case 21: case 23: case 25: push(local(u1(pc + 1))); len = 2; break;
                    case 22: case 24: push(V.WIDE); len = 2; break;
                    case 26: case 27: case 28: case 29: case 34: case 35: case 36: case 37:
                    case 42: case 43: case 44: case 45:
                        push(local((op - 26) % 4)); break;
                    case 30: case 31: case 32: case 33: case 38: case 39: case 40: case 41: push(V.WIDE); break;
                    case 46: case 48: case 50: case 51: case 52: case 53: popN(2); push(V.UNKNOWN); break;
                    case 47: case 49: popN(2); push(V.WIDE); break;
                    case 54: case 55: case 56: case 57: case 58: store(u1(pc + 1), pop()); len = 2; break;
                    default:
                        if (op >= 59 && op <= 78) { store((op - 59) % 4, pop()); break; }
                        if (op >= 79 && op <= 86) {
                            V val = pop(), idx = pop(), arr = pop();
                            if (op == 83 && arr.elements != null) {
                                try {
                                    int ix = Integer.parseInt(idx.str);
                                    while (arr.elements.size() <= ix) arr.elements.add(V.UNKNOWN);
                                    arr.elements.set(ix, val);
                                } catch (RuntimeException e) { arr.elements.add(val); }
                            }
                            break;
                        }
                        if (op >= 96 && op <= 131) { arith(op); break; }
                        if (op >= 133 && op <= 147) {
                            pop();
                            push(op == 133 || op == 135 || op == 138 || op == 140 || op == 141 || op == 143
                                    ? V.WIDE : V.UNKNOWN);
                            break;
                        }
                        len = control(op, pc);
                }
                if (len <= 0) { afterJump = true; len = -len; }
                if (len == 0) return;
                pc += len;
            }
        }

        void ldc(int i) {
            int t = cp.tag[i];
            if (t == 8) push(new V(null, cp.utf(cp.a[i]), false));
            else if (t == 3) push(new V(null, String.valueOf(cp.val[i]), false));
            else push(V.UNKNOWN);
        }

        void arith(int op) {
            boolean wide;
            if (op <= 115) {           // add, sub, mul, div, rem: i l f d each
                wide = (op - 96) % 2 == 1;
            } else if (op <= 119) {
                wide = (op - 116) % 2 == 1;
                pop(); push(wide ? V.WIDE : V.UNKNOWN); return;
            } else if (op <= 125) {
                wide = op == 121 || op == 123 || op == 125;
            } else {
                wide = op == 127 || op == 129 || op == 131;
            }
            popN(2);
            push(wide ? V.WIDE : V.UNKNOWN);
        }

        /// Returns the instruction length, negated when control does not fall
        /// through (the stack is unknown at the next instruction).
        int control(int op, int pc) {
            switch (op) {
                case 87: pop(); return 1;
                case 88: { V v = pop(); if (!v.wide) pop(); return 1; }
                case 89: { V v = pop(); push(v); push(v); return 1; }
                case 90: { V a = pop(), b = pop(); push(a); push(b); push(a); return 1; }
                case 91: { V a = pop(), b = pop(); if (b.wide) { push(a); push(b); push(a); }
                           else { V c = pop(); push(a); push(c); push(b); push(a); } return 1; }
                case 92: { V a = pop(); if (a.wide) { push(a); push(a); }
                           else { V b = pop(); push(b); push(a); push(b); push(a); } return 1; }
                case 93: case 94: { V a = pop(), b = pop(); push(a); push(b); push(a); return 1; }
                case 95: { V a = pop(), b = pop(); push(a); push(b); return 1; }
                case 132: return 3;
                case 148: case 149: case 150: case 151: case 152: popN(2); push(V.UNKNOWN); return 1;
                case 153: case 154: case 155: case 156: case 157: case 158: case 198: case 199: pop(); branch(pc); return 3;
                case 159: case 160: case 161: case 162: case 163: case 164: case 165: case 166: popN(2); branch(pc); return 3;
                case 167: return -3;
                case 168: push(V.UNKNOWN); return 3;
                case 169: return -2;
                case 170: {
                    pop();
                    int p = (pc + 4) & ~3;
                    int lo = s4(p + 4), hi = s4(p + 8);
                    return -((p + 12 + 4 * (hi - lo + 1)) - pc);
                }
                case 171: {
                    pop();
                    int p = (pc + 4) & ~3;
                    int npairs = s4(p + 4);
                    return -((p + 8 + 8 * npairs) - pc);
                }
                case 172: case 173: case 174: case 175: case 176: case 177: stack.clear(); return -1;
                case 178: push(fieldValue(u2(pc + 1))); return 3;
                case 179: pop(); return 3;
                case 180: pop(); push(fieldValue(u2(pc + 1))); return 3;
                case 181: popN(2); return 3;
                case 182: case 183: case 184: invoke(op, u2(pc + 1), pc); return 3;
                case 185: invoke(op, u2(pc + 1), pc); return 5;
                case 186: {
                    String d = cp.indy(u2(pc + 1))[1];
                    popN(argCount(d));
                    pushReturn(d, V.UNKNOWN);
                    return 5;
                }
                case 187: {
                    String c = cp.cls(u2(pc + 1));
                    V v = new V("new:" + c, null, false);
                    v.form = extendsClass(c, "com/codename1/ui/Form");
                    push(v);
                    return 3;
                }
                case 188: pop(); push(V.UNKNOWN); return 2;
                case 189: { pop(); V arr = new V(null, null, false); arr.elements = new ArrayList<>(); push(arr); return 3; }
                case 190: pop(); push(V.UNKNOWN); return 1;
                case 191: stack.clear(); return -1;
                case 192: return 3;
                case 193: pop(); push(V.UNKNOWN); return 3;
                case 194: case 195: pop(); return 1;
                case 196: {
                    int wop = u1(pc + 1);
                    int idx = u2(pc + 2);
                    if (wop == 132) return 6;
                    if (wop >= 21 && wop <= 25) push(wop == 22 || wop == 24 ? V.WIDE : local(idx));
                    else if (wop >= 54 && wop <= 58) store(idx, pop());
                    else if (wop == 169) return -4;
                    return 4;
                }
                case 197: popN(u1(pc + 3)); push(V.UNKNOWN); return 4;
                case 200: return -5;
                case 201: push(V.UNKNOWN); return 5;
                default:
                    // An opcode this reader does not know: stop interpreting this
                    // method rather than guess at a length.
                    return 0;
            }
        }

        V fieldValue(int ref) {
            String d = cp.ref(ref)[2];
            return d.equals("J") || d.equals("D") ? V.WIDE : V.UNKNOWN;
        }

        void pushReturn(String desc, V v) {
            String r = desc.substring(desc.indexOf(')') + 1);
            if (r.equals("V")) return;
            push(r.equals("J") || r.equals("D") ? V.WIDE : v);
        }

        void invoke(int op, int ref, int pc) {
            String[] m = cp.ref(ref);
            String owner = m[0], name = m[1], d = m[2];
            List<String> params = params(d);
            V[] args = new V[params.size()];
            for (int i = args.length - 1; i >= 0; i--) args[i] = pop();
            V recv = op == 184 ? null : pop();

            V result = V.UNKNOWN;
            if (owner.equals("com/codename1/ui/FontImage")) {
                if (op == 184 && (name.equals("createMaterial") || name.equals("createFixed")
                        || name.equals("create") || name.equals("createFromFont"))) {
                    result = new V("baked:FontImage." + name, null, false);
                } else if (op != 184 && recv != null && recv.baked()) {
                    result = recv;          // toImage(), scaled(...), ... keep the snapshot
                }
                if (op == 184 && (name.equals("setMaterialIcon") || name.equals("setFontIcon") || name.equals("setIcon"))
                        && !params.isEmpty() && (params.get(0).equals("Lcom/codename1/ui/Label;")
                        || params.get(0).equals("Lcom/codename1/ui/IconHolder;"))) {
                    report("static-icon", false, pc, "FontImage." + name + "(component, ...) paints the glyph once from"
                            + " the current style; it is not repainted for dark mode, pressed/disabled or a theme change."
                            + " Use the instance method: component.setMaterialIcon(FontImage.MATERIAL_..." + "[, sizeMm]).");
                }
            } else if (owner.equals("com/codename1/ui/Image") && op != 184 && recv != null && recv.baked()) {
                result = recv;
            }

            // baked icon handed to a component
            if (ICON_SETTERS.contains(name) && op != 184) {
                for (V a : args) {
                    if (a.baked()) {
                        report("baked-icon", false, pc, name + "(" + a.tag.substring(6) + "(...)) freezes the icon's"
                                + " colour at creation -- wrong in dark mode and in pressed/disabled states. Use "
                                + "component.setMaterialIcon(FontImage.MATERIAL_...[, sizeMm]) instead (setIconUIID(\"X\") first"
                                + " for another UIID's colour).");
                        break;
                    }
                }
            }
            if (name.equals("<init>") && owner.startsWith("com/codename1/")) {
                for (V a : args) {
                    if (a.baked()) {
                        report("baked-icon", false, pc, "new " + simple(owner) + "(" + a.tag.substring(6)
                                + "(...)) freezes the icon's colour at creation -- wrong in dark mode and in"
                                + " pressed/disabled states. Construct it without the image and call"
                                + " setMaterialIcon(FontImage.MATERIAL_...[, sizeMm]).");
                        break;
                    }
                }
            }

            // sentence-length text in a single-line Label
            if (owner.equals("com/codename1/ui/Label") && name.equals("<init>") && args.length >= 1
                    && params.get(0).equals("Ljava/lang/String;") && longText(args[0].str)) {
                report("long-label", false, pc, "Label(\"" + trunc(args[0].str) + "\") is " + args[0].str.length()
                        + " characters; a Label is one line and ends in \"...\" when it does not fit. Use SpanLabel.");
            }
            if (name.equals("setText") && recv != null && recv.isNew("com/codename1/ui/Label")
                    && args.length == 1 && longText(args[0].str)) {
                report("long-label", false, pc, "a Label's text is set to \"" + trunc(args[0].str) + "\" ("
                        + args[0].str.length() + " characters); a Label is one line. Use SpanLabel.");
            }

            // wrapping components in a row. Measured on the JavaSE port with the
            // Material theme: in BoxLayout.X a SpanLabel that is NOT the last item
            // takes its whole unwrapped width and pushes what follows off screen
            // (0 px wide); as the last item it gets the remainder and wraps. In a
            // FlowLayout it does not share the row at all and drops to its own.
            if (owner.equals("com/codename1/ui/layouts/BoxLayout") && name.startsWith("encloseX")) {
                for (V a : args) {
                    List<V> items = a.elements != null ? a.elements : List.of(a);
                    for (int i = 0; i < items.size() - 1; i++) {
                        if (wrap(items.get(i))) {
                            report("span-in-row", false, pc, simple(items.get(i).tag.substring(4)) + " before the"
                                    + " end of BoxLayout." + name + "(...) takes its whole unwrapped width and pushes the"
                                    + " components after it off screen. Make it the last item, or use a BorderLayout"
                                    + " with it in CENTER.");
                        }
                    }
                }
            }
            if (owner.equals("com/codename1/ui/layouts/FlowLayout") && name.startsWith("enclose")) {
                for (V a : args) {
                    List<V> items = a.elements != null ? a.elements : List.of(a);
                    if (items.size() < 2) continue;
                    for (V it : items) {
                        if (wrap(it)) {
                            report("span-in-row", false, pc, simple(it.tag.substring(4)) + " inside FlowLayout."
                                    + name + "(...) never shares a row: it drops below the other components. Use a"
                                    + " BorderLayout with it in CENTER (the others EAST/WEST), or BoxLayout.encloseX"
                                    + " with it last.");
                        }
                    }
                }
            }
            if (owner.equals("com/codename1/ui/layouts/BorderLayout") && name.startsWith("center")
                    && name.endsWith("EastWest") && args.length == 3) {
                for (int i = 1; i < 3; i++) {
                    if (wrap(args[i])) {
                        report("span-in-row", false, pc, simple(args[i].tag.substring(4)) + " in the "
                                + (i == 1 ? "EAST" : "WEST") + " slot of BorderLayout." + name + "(...) takes its whole"
                                + " unwrapped width and squeezes CENTER to nothing. Put the text in CENTER.");
                    }
                }
            }
            if (owner.equals("com/codename1/ui/layouts/BorderLayout") && (name.equals("east") || name.equals("west"))
                    && args.length == 1 && wrap(args[0])) {
                report("span-in-row", false, pc, simple(args[0].tag.substring(4)) + " in BorderLayout." + name
                        + "(...) takes its whole unwrapped width and squeezes CENTER to nothing. Put the text in CENTER.");
            }
            if ((name.equals("add") || name.equals("addComponent")) && args.length == 2 && op != 184
                    && ("East".equals(args[0].str) || "West".equals(args[0].str)) && wrap(args[1])) {
                report("span-in-row", false, pc, simple(args[1].tag.substring(4)) + " added to BorderLayout."
                        + args[0].str.toUpperCase(java.util.Locale.ROOT) + " takes its whole unwrapped width and"
                        + " squeezes CENTER to nothing. Put the text in CENTER.");
            }

            // constant UIIDs
            if (name.equals("setUIID") && op != 184 && args.length >= 1 && args[0].str != null
                    && params.get(0).equals("Ljava/lang/String;")) {
                useUiid(args[0].str, pc);
            }
            if (name.equals("<init>") && UIID_CTOR_OWNERS.contains(owner) && args.length >= 2
                    && params.get(params.size() - 1).equals("Ljava/lang/String;")) {
                useUiid(args[args.length - 1].str, pc);
            }

            // inline styling
            // (setBgTransparency(0) only clears a background -- theme neutral -- and
            // calls on a Style built in this method style an offscreen paint, not a
            // component; neither is reported)
            if (owner.equals("com/codename1/ui/plaf/Style") && STYLE_SETTERS.contains(name)
                    && !(name.equals("setBgTransparency") && args.length >= 1 && "0".equals(args[0].str))
                    && !(recv != null && recv.isNew("com/codename1/ui/plaf/Style") && noteStyle(recv, name))) {
                inlineStyle.add(name);
                if (inlineStylePc < 0) inlineStylePc = pc;
            }

            // a Style built here and then attached to a component is inline styling after all
            if (STYLE_ATTACH.contains(name) && op != 184 && args.length == 1 && args[0].styleCalls != null) {
                inlineStyle.addAll(args[0].styleCalls);
                if (inlineStylePc < 0) inlineStylePc = pc;
            }

            result = layoutRules(op, owner, name, params, args, recv, pc, result);

            if (name.equals("<init>")) return;    // the receiver copy left by DUP stays tagged
            pushReturn(d, result);
        }

        boolean noteStyle(V style, String setter) {
            if (style.styleCalls == null) style.styleCalls = new java.util.TreeSet<>();
            style.styleCalls.add(setter);
            return true;
        }

        // ------------------------------------------------------------ layout
        static String layoutOf(V v) {
            if (v == null) return null;
            if (v.layout != null && v.tag != null && v.tag.startsWith("layout:")) return v.layout;
            if (v.tag == null || !v.tag.startsWith("new:com/codename1/ui/layouts/")) return null;
            String c = v.tag.substring(4);
            if (c.endsWith("/BorderLayout")) return "border";
            if (c.endsWith("/BoxLayout")) return "box";
            if (c.endsWith("/FlowLayout")) return "flow";
            if (c.endsWith("/FoldLayout")) return "border";   // Form.setLayout turns scrolling off for it too
            return "other";
        }

        static V layoutValue(String kind) { V v = new V("layout:" + kind, null, false); v.layout = kind; return v; }

        static V containerWith(String kind) {
            V v = new V("new:com/codename1/ui/Container", null, false);
            v.layout = kind;
            return v;
        }

        /// "peer" for a native peer, "scroll" for a component that scrolls itself, else null
        static String sizesItself(V v) {
            if (v == null || v.tag == null) return v != null && v.scrollY ? "scroll" : null;
            if (v.tag.equals("peer:video")) return "peer";
            if (v.tag.startsWith("new:")) {
                String c = v.tag.substring(4);
                if (PEERS.contains(c)) return "peer";
                if (SCROLLERS.contains(c)) return "scroll";
            }
            return v.scrollY ? "scroll" : null;
        }

        static String what(V v) {
            if (v.tag != null && v.tag.equals("peer:video")) return "the video component";
            if (v.tag != null && v.tag.startsWith("new:") && !v.scrollY) return simple(v.tag.substring(4));
            return "a scrollable " + (v.tag != null && v.tag.startsWith("new:") ? simple(v.tag.substring(4)) : "container");
        }

        static boolean scrollsY(V parent) {
            if (parent.scrollY) return true;
            return parent.form && parent.layout != null && !parent.layout.equals("border") && !parent.noScroll;
        }

        /// A child that sizes itself placed where it is handed only its preferred size.
        void place(V parent, String constraint, V child, int pc) {
            String kind = sizesItself(child);
            if (kind == null || parent == null) return;
            String w = what(child);
            String fix = " Put it in BorderLayout.CENTER of a BorderLayout container (a Form: new Form(title,"
                    + " new BorderLayout())); CENTER is the one slot that stretches its component and turns off"
                    + " the scrolling around it.";
            if (constraint != null) {
                // EAST/WEST get the full height, so a vertical scroller there is sized;
                // a native peer still gets only its preferred width.
                boolean side = constraint.equals("East") || constraint.equals("West");
                if (constraint.equals("North") || constraint.equals("South") || (side && kind.equals("peer"))) {
                    report("needs-center", false, pc, w + " in BorderLayout." + constraint.toUpperCase(java.util.Locale.ROOT)
                            + " gets only its preferred size, which for a " + (kind.equals("peer") ? "native peer" : "scroller")
                            + " is a guess." + fix);
                }
                return;
            }
            if (scrollsY(parent)) {
                report("nested-scroll", false, pc, w + " inside a parent that already scrolls on Y"
                        + (parent.form ? " (a Form's content pane scrolls unless it is a BorderLayout)" : "")
                        + ": the gestures fight and the inner one gets its full height, so it never scrolls." + fix);
            } else if ("box".equals(parent.layout) || "flow".equals(parent.layout)) {
                report("needs-center", false, pc, w + " in a " + (parent.layout.equals("box") ? "BoxLayout" : "FlowLayout")
                        + " gets only its preferred size, not the space on screen." + fix);
            }
        }

        V layoutRules(int op, String owner, String name, List<String> params, V[] args, V recv, int pc, V result) {
            boolean ui = reachesCn1(owner)
                    || (recv != null && recv.tag != null && recv.tag.startsWith("this:"));
            // layout factories
            if (op == 184 && owner.equals("com/codename1/ui/layouts/BoxLayout")) {
                if (name.equals("x") || name.equals("y") || name.startsWith("xCenter") || name.startsWith("yCenter")
                        || name.equals("yLast") || name.equals("xRight")) return layoutValue("box");
                if (name.startsWith("enclose")) { encloseCheck(args, "box", pc); return containerWith("box"); }
            }
            if (op == 184 && owner.equals("com/codename1/ui/layouts/FlowLayout") && name.startsWith("enclose")) {
                encloseCheck(args, "flow", pc);
                return containerWith("flow");
            }
            if (op == 184 && owner.equals("com/codename1/ui/layouts/BorderLayout") && !params.isEmpty()
                    && params.get(0).equals("Lcom/codename1/ui/Component;")) {
                String[] slots = name.equals("north") ? new String[]{"North"} : name.equals("south") ? new String[]{"South"}
                        : name.equals("east") ? new String[]{"East"} : name.equals("west") ? new String[]{"West"}
                        : name.startsWith("centerCenterEastWest") || name.startsWith("centerEastWest")
                        ? new String[]{null, "East", "West"} : new String[0];
                V box = containerWith("border");
                for (int i = 0; i < slots.length && i < args.length; i++) {
                    if (slots[i] != null) place(box, slots[i], args[i], pc);
                }
                return box;
            }
            // scrolling
            if (op != 184 && reachesCn1(owner) && (name.equals("setScrollable") || name.equals("setScrollableY")) && args.length == 1
                    && params.get(0).equals("Z")) {
                if ("1".equals(args[0].str)) {
                    if (recv != null && recv.mutable()) { recv.scrollY = true; recv.noScroll = false; }
                    if (name.equals("setScrollable")) {
                        report("scrollable-both", false, pc, "setScrollable(true) scrolls on BOTH axes; a screen"
                                + " scrolls on one. Use setScrollableY(true) (or setScrollableX(true) for a"
                                + " horizontal strip).");
                    }
                } else if ("0".equals(args[0].str)) {
                    if (recv != null && recv.mutable()) { recv.noScroll = true; recv.scrollY = false; }
                }
            }

            // explicit sizes
            if (op != 184 && reachesCn1(owner) && SIZE_SETTERS.contains(name) && args.length >= 1 && !extendsClass(cls, "com/codename1/ui/layouts/Layout")
                    && !method.equals("layoutContainer") && !owner.startsWith("com/codename1/ui/geom/")
                    && !owner.equals("com/codename1/ui/plaf/Style") && !owner.startsWith("com/codename1/ui/Image")
                    && (params.get(0).equals("I") || params.get(0).equals("Lcom/codename1/ui/geom/Dimension;"))) {
                boolean preferred = name.startsWith("setPreferred");
                // A literal pixel count is wrong on every other density; a size computed in
                // millimetres (CN.convertToPixels) is at least density independent, and a media
                // tile or avatar of a fixed physical size is a fair use of it.
                // setPreferredSize(new Dimension(0, 0)) hides a component; core does it too
                boolean zero = "0".equals(args[0].str) || "zero".equals(args[0].layout);
                boolean literal = args[0].str != null || "const".equals(args[0].layout);
                if (zero) preferred = false;
                if (preferred) report("explicit-size", !literal, pc, literal
                        ? name + "(...) with a constant fixes a size in pixels: wrong on every other density, font"
                        + " scale and orientation. Let the layout manager size it: BorderLayout.CENTER to fill,"
                        + " GridLayout or TableLayout for proportions, padding and margin in mm in theme.css."
                        : name + "(...) overrides what the layout would give this component. Prefer the layout's"
                        + " own constraints (BorderLayout.CENTER to fill, GridLayout/TableLayout for proportions,"
                        + " padding in theme.css); keep a fixed physical size, in mm, only for a media tile or avatar.");
                else if (!zero) report("explicit-size", true, pc,
                        name + "(...) on a component the layout manages is overwritten on the next layout pass."
                        + " Size it with its layout's constraints; this is only right for an offscreen render.");
            }

            if (op == 184 || recv == null || !recv.mutable()) return result;

            if (name.equals("<init>") && owner.equals("com/codename1/ui/geom/Dimension") && args.length == 2
                    && args[0].str != null && args[1].str != null) {
                recv.layout = "0".equals(args[0].str) && "0".equals(args[1].str) ? "zero" : "const";
                return result;
            }
            // constructors and setLayout
            if (name.equals("<init>") && (owner.equals("com/codename1/ui/Container") || owner.equals("com/codename1/ui/Form")
                    || recv.form)) {
                String l = null;
                for (V a : args) { if (layoutOf(a) != null) { l = layoutOf(a); break; } }
                if (l == null && (owner.equals("com/codename1/ui/Container") || owner.equals("com/codename1/ui/Form"))) {
                    boolean hasLayoutParam = params.contains("Lcom/codename1/ui/layouts/Layout;");
                    l = hasLayoutParam ? "other" : owner.equals("com/codename1/ui/Form") ? "flow" : "flow";
                }
                if (l != null) {
                    recv.layout = l;
                    if (recv.tag != null && recv.tag.equals("this:" + cls) && recv.form) CLASS_LAYOUT.put(cls, l);
                }
                return result;
            }
            if (!ui) return result;
            if (name.equals("setLayout") && args.length == 1) {
                String l = layoutOf(args[0]);
                recv.layout = l != null ? l : "other";
                if (recv.tag != null && recv.tag.equals("this:" + cls) && recv.form) CLASS_LAYOUT.put(cls, recv.layout);
            }
            if (name.equals("getVideoComponent")) return new V("peer:video", null, false);

            // placement
            if ((name.equals("add") || name.equals("addComponent")) && args.length >= 1) {
                if (args.length == 1) place(recv, null, args[0], pc);
                else if (args.length == 2 && params.get(0).equals("I")) place(recv, null, args[1], pc);
                else if (args.length == 2) place(recv, args[0].str, args[1], pc);
            }
            return result;
        }

        void encloseCheck(V[] args, String kind, int pc) {
            V parent = containerWith(kind);
            for (V a : args) {
                if (a.elements != null) { for (V e : a.elements) place(parent, null, e, pc); }
                else place(parent, null, a, pc);
            }
        }

        boolean wrap(V v) {
            return v.tag != null && v.tag.startsWith("new:") && WRAP_CLASSES.contains(v.tag.substring(4));
        }

        void useUiid(String uiid, int pc) {
            if (uiid == null || uiid.isEmpty()) return;
            USED_UIIDS.putIfAbsent(uiid, cls + "\t" + displayMethod() + "\t" + file + "\t"
                    + (lines.length > pc ? lines[pc] : 0));
        }
    }

    static boolean longText(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.length() >= LONG_LABEL_CHARS) return true;
        // a short sentence still wraps on a phone: 6+ words ending in punctuation
        return t.split("\\s+").length >= 6 && (t.endsWith(".") || t.endsWith("?") || t.endsWith("!"));
    }

    static String trunc(String s) { return s.length() <= 30 ? s : s.substring(0, 29) + "..."; }

    static int argCount(String desc) { return params(desc).size(); }

    static List<String> params(String desc) {
        List<String> out = new ArrayList<>();
        int i = 1;
        while (desc.charAt(i) != ')') {
            int start = i;
            while (desc.charAt(i) == '[') i++;
            if (desc.charAt(i) == 'L') i = desc.indexOf(';', i);
            i++;
            out.add(desc.substring(start, i));
        }
        return out;
    }
}
