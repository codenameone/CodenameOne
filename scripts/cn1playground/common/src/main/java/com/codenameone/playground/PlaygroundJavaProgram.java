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
package com.codenameone.playground;

import com.codename1.io.Util;
import com.codename1.tools.javac.JavaCompiler;
import com.codename1.tools.javac.ScriptPart;
import com.codename1.util.StringUtil;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// A script as an application's main class: the source Download puts in the project. It
/// shows what the preview shows, by the preview's rules ({@link PlaygroundRunner}).
final class PlaygroundJavaProgram {
    static final String CONTEXT = "PlaygroundContext";
    /// What an application has for the `ctx` a script was handed.
    static final String CONTEXT_SOURCE = "package com.codenameone.playground;\n\n"
            + "import com.codename1.io.Log;\n"
            + "import com.codename1.ui.Container;\n"
            + "import com.codename1.ui.Display;\n"
            + "import com.codename1.ui.Form;\n"
            + "import com.codename1.ui.layouts.BorderLayout;\n"
            + "import com.codename1.ui.util.Resources;\n\n"
            + "/** The {@code ctx} of a program written in the Playground. */\n"
            + "public final class PlaygroundContext {\n"
            + "    public static final PlaygroundContext ctx = new PlaygroundContext();\n\n"
            + "    private final Container previewRoot = new Container(new BorderLayout());\n\n"
            + "    public static PlaygroundContext getCurrent() {\n"
            + "        return ctx;\n"
            + "    }\n\n"
            + "    public void log(String message) {\n"
            + "        Log.p(message);\n"
            + "    }\n\n"
            + "    public static void debug(String message) {\n"
            + "        Log.p(message);\n"
            + "    }\n\n"
            + "    public void setTitle(String title) {\n"
            + "        if (getHostForm() != null) {\n"
            + "            getHostForm().setTitle(title);\n"
            + "        }\n"
            + "    }\n\n"
            + "    public Container getPreviewRoot() {\n"
            + "        return previewRoot;\n"
            + "    }\n\n"
            + "    public void refreshPreview() {\n"
            + "        previewRoot.revalidate();\n"
            + "    }\n\n"
            + "    public void clearPreview() {\n"
            + "        previewRoot.removeAll();\n"
            + "        refreshPreview();\n"
            + "    }\n\n"
            + "    public Resources getTheme() {\n"
            + "        return Resources.getGlobalResources();\n"
            + "    }\n\n"
            + "    public Form getHostForm() {\n"
            + "        return Display.getInstance().getCurrent();\n"
            + "    }\n"
            + "}\n";
    private static final String CONTEXT_CLASS = "com.codenameone.playground.PlaygroundContext";
    private static final String CONTEXT_IMPORT = "import static " + CONTEXT_CLASS + ".ctx;\n";
    /// Members the main class has from `Lifecycle` or gets here; a script's own of the
    /// same name go into a class apart.
    private static final String TAKEN = " init start stop destroy runApp showFirst showResult runProgram ";

    final String mainClass;
    final String source;

    private PlaygroundJavaProgram(String mainClass, String source) {
        this.mainClass = mainClass;
        this.source = source;
    }

    private final StringBuilder imports = new StringBuilder();
    private final StringBuilder types = new StringBuilder();
    private final StringBuilder members = new StringBuilder();
    private final StringBuilder statements = new StringBuilder();
    private final List<String> locals = new ArrayList<String>();
    private String value;
    private String form;
    private boolean returns;
    private boolean endsInReturn;
    /// The names in the script's own `name.show();` statements.
    private final List<String> shownNames = new ArrayList<String>();
    /// Variables that hold a form for certain.
    private final List<String> forms = new ArrayList<String>();
    private boolean apart;
    /// `ctx` is, at least in places, the script's own.
    private boolean ownContext;
    /// What the launcher calls the script's class and its body: names the script has not.
    private String scriptClass;
    private String scriptMethod;

    private PlaygroundJavaProgram(List<ScriptPart> parts) {
        this(null, null);
        boolean mayBeForm = false;
        for (ScriptPart part : parts) {
            switch (part.getKind()) {
                case IMPORT:
                    append(imports, part, part.getText(), "");
                    break;
                case TYPE:
                    append(types, part, withoutPublic(part), "");
                    break;
                case MEMBER:
                    append(members, part, part.getText(), "    ");
                    apart |= part.getName() != null && TAKEN.indexOf(" " + part.getName() + " ") >= 0;
                    break;
                case VALUE:
                    value = part.getText();
                    break;
                default:
                    append(statements, part, part.getText(), "        ");
                    locals.addAll(part.getLocals());
                    if (!part.getLocals().isEmpty()) {
                        if ("Form".equals(part.getLocalType()) && isNew(part)) {
                            forms.add(part.getLocals().get(0));
                            if (form == null && !mayBeForm) {
                                form = part.getLocals().get(0);
                            }
                        } else if (!mayBeForm) {
                            mayBeForm = mayBeForm(part, parts);
                        }
                    }
                    endsInReturn = part.getKind() == ScriptPart.Kind.RETURN;
                    returns |= endsInReturn;
                    int show = part.getText().indexOf(".show();");
                    if (show > 0) {
                        shownNames.add(part.getText().substring(0, show));
                    }
                    break;
            }
        }
        String code = code(statements.toString());
        for (int i = forms.size() - 1; i >= 0; i--) {
            if (assignments(code, forms.get(i)) > 1) {
                forms.remove(i);
            }
        }
        if (!forms.contains(form)) {
            form = null;
        }
    }

    /// Whether the first variable of a statement is given a new object of its declared type.
    private static boolean isNew(ScriptPart part) {
        String code = code(part.getText());
        int at = skipSpace(code, indexOfWord(code, part.getLocals().get(0), 0) + part.getLocals().get(0).length());
        if (at >= code.length() || code.charAt(at) != '=') {
            return false;
        }
        at = skipSpace(code, at + 1);
        return code.startsWith("new ", at) && part.getLocalType() != null
                && indexOfWord(code, part.getLocalType(), at) == skipSpace(code, at + 4);
    }

    /// Whether a variable may hold a form although it is not declared as one that is there:
    /// what it holds then decides, when the program runs.
    private static boolean mayBeForm(ScriptPart part, List<ScriptPart> parts) {
        String type = part.getLocalType();
        if (type == null || type.endsWith("Form") || type.endsWith("Dialog")) {
            return true;
        }
        for (ScriptPart other : parts) {
            // Its own classes, and those inside them.
            if (other.getKind() == ScriptPart.Kind.TYPE && indexOfWord(code(other.getText()), type, 0) >= 0) {
                return true;
            }
        }
        return ("Object".equals(type) || "Component".equals(type) || "Container".equals(type))
                && (part.getLocals().size() > 1 || !isNew(part));
    }

    private static int assignments(String code, String name) {
        int count = 0;
        for (int at = indexOfWord(code, name, 0); at >= 0; at = indexOfWord(code, name, at + 1)) {
            int next = skipSpace(code, at + name.length());
            if (next < code.length() && code.charAt(next) == '=' && !code.startsWith("==", next)) {
                count++;
            }
        }
        return count;
    }

    static PlaygroundJavaProgram of(String script, String packageName, String name) throws IOException {
        List<ScriptPart> parts = JavaCompiler.scriptParts(script);
        String pkg = "package " + packageName + ";\n\n";
        if (parts == null) {
            // Not Java yet; it goes where it belongs once it is.
            return new PlaygroundJavaProgram(name, pkg + "import com.codename1.system.Lifecycle;\n\n"
                    + "public class " + name + " extends Lifecycle {\n    @Override\n    public void runApp() {\n"
                    + indent(script, "        ") + "    }\n}\n");
        }
        boolean own = declaresContext(script);
        List<String> typeNames = new ArrayList<String>();
        boolean onlyTypes = true;
        String lifecycle = null;
        String mainClass = name;
        for (ScriptPart part : parts) {
            onlyTypes &= part.getKind() == ScriptPart.Kind.IMPORT || part.getKind() == ScriptPart.Kind.TYPE;
            if (part.getKind() == ScriptPart.Kind.TYPE) {
                if (lifecycle == null && isLifecycle(part, parts)) {
                    lifecycle = part.getName();
                }
                typeNames.add(part.getName());
            }
        }
        for (int i = 1; typeNames.contains(mainClass); i++) {
            mainClass = "PlaygroundApp" + (i == 1 ? "" : String.valueOf(i));
        }
        if (onlyTypes && lifecycle != null) {
            StringBuilder out = new StringBuilder(pkg);
            for (ScriptPart part : parts) {
                append(out, part, lifecycle.equals(part.getName()) || part.getKind() == ScriptPart.Kind.IMPORT
                        ? part.getText() : withoutPublic(part), "");
            }
            String source = own ? out.toString() : logToConsole(out.toString());
            if (usesContext(source)) {
                source = pkg + CONTEXT_IMPORT + source.substring(pkg.length());
            }
            return new PlaygroundJavaProgram(lifecycle, PlaygroundRunner.addMissingImports(lifecycle, source));
        }
        PlaygroundJavaProgram program = new PlaygroundJavaProgram(parts);
        program.ownContext = own;
        program.scriptClass = unused("PlaygroundProgram", script);
        program.scriptMethod = unused("runPlaygroundScript", script);
        String call = PlaygroundRunner.entryCall(script);
        String apart = null;
        if (call == null && !program.returns && !program.apart) {
            String plain = PlaygroundRunner.addMissingImports(mainClass, pkg + program.log(program.mainClass(mainClass)));
            if (!usesContext(plain) && PlaygroundRunner.compiles(mainClass, plain)) {
                return new PlaygroundJavaProgram(mainClass, plain);
            }
            apart = usesContext(plain) ? null : plain;
        }
        // It throws a checked exception, returns, uses ctx or has an entry of its own.
        String source = PlaygroundRunner.addMissingImports(mainClass,
                pkg + program.launcher(mainClass, call, onlyTypes));
        if (!program.endsInReturn && program.returnsEarly() && !PlaygroundRunner.compiles(mainClass, source)) {
            // An if and its else may both return: nothing can follow them.
            program.endsInReturn = true;
            String ended = PlaygroundRunner.addMissingImports(mainClass,
                    pkg + program.launcher(mainClass, call, onlyTypes));
            if (PlaygroundRunner.compiles(mainClass, ended)) {
                return new PlaygroundJavaProgram(mainClass, ended);
            }
        }
        return new PlaygroundJavaProgram(mainClass,
                apart != null && !PlaygroundRunner.compiles(mainClass, source) ? apart : source);
    }

    /// The statements as `runApp()`.
    private String mainClass(String name) {
        StringBuilder out = header(name);
        out.append(members);
        if (members.length() > 0) {
            out.append('\n');
        }
        out.append("    @Override\n    public void runApp() {\n").append(statements);
        boolean shows = false;
        for (String shown : forms) {
            // It runs whatever else the script does.
            shows |= shownNames.contains(shown);
        }
        boolean showFirst = false;
        List<String> others = new ArrayList<String>(locals);
        others.remove(value);
        if (value != null && others.isEmpty()) {
            out.append("        showResult(").append(value).append(");\n");
        } else if (value != null) {
            out.append("        if (!showResult(").append(value).append(")) {\n            showFirst(")
                    .append(list(others)).append(");\n        }\n");
            showFirst = true;
        } else if (!shows && form != null && !mentions(".show") && !mentions("::")) {
            out.append("        ").append(form).append(".show();\n");
        } else if (!shows && !locals.isEmpty()) {
            out.append("        showFirst(").append(list(locals)).append(");\n");
            showFirst = true;
        }
        out.append("    }\n");
        if (showFirst) {
            out.append(SHOW_FIRST);
        }
        if (showFirst || value != null) {
            out.append(showResult(name));
        }
        return out.append("}\n").append(types).toString();
    }

    /// The script in a class of its own, entered as the Playground does.
    private String launcher(String name, String call, boolean onlyTypes) {
        String body = log(members + "\n" + statements + "\n" + (value == null ? "" : value));
        boolean ctx = usesContext(body) || usesContext(log(types.toString())) || usesContext(imports.toString());
        StringBuilder out = header(name);
        if (ctx) {
            // The Playground gives the name to all of a script, its methods and classes included.
            out.insert(0, CONTEXT_IMPORT);
        }
        out.append("    @Override\n    public void runApp() {\n"
                + "        try {\n"
                + "            Object result = runProgram();\n"
                + "            // The script's value, if it has one, and then its variables.\n"
                + "            Object[] values = " + values(call != null || onlyTypes) + ";\n"
                + "            if (values.length > 0 && !showResult(values[0])) {\n"
                + "                showFirst(values);\n"
                + "            }\n"
                + "        } catch (Throwable t) {\n"
                + "            com.codename1.io.Log.e(t);\n"
                + "        }\n"
                + "    }\n\n"
                + "    private static Object runProgram() throws Throwable {\n");
        if (!onlyTypes) {
            out.append("        " + scriptClass + " script = new " + scriptClass + "();\n");
            out.append("        Object values = script." + scriptMethod + "();\n");
        }
        out.append(call == null ? onlyTypes ? "        return null;\n" : "        return values;\n"
                : ctx ? call : StringUtil.replaceAll(call, "(Object) ctx", "(Object) null"));
        out.append("    }\n").append(SHOW_FIRST).append(showResult(name)).append("}\n");
        if (!onlyTypes) {
            out.append("\nclass " + scriptClass + " {\n").append(log(members.toString()));
            if (members.length() > 0) {
                out.append('\n');
            }
            out.append("    Object " + scriptMethod + "() throws Throwable {\n").append(log(statements.toString()));
            if (!endsInReturn) {
                out.append("        return new Object[] {").append(value == null ? "null" : log(value))
                        .append(locals.isEmpty() ? "" : ", ").append(list(locals))
                        .append(returnsEarly() ? ", this" : "").append("};\n");
            }
            out.append("    }\n}\n");
        }
        return out.append(log(types.toString())).toString();
    }

    /// The launcher's list of what there is to show. An array that the script itself
    /// returns is a value like any other, as in the preview.
    private String values(boolean oneValue) {
        if (oneValue || endsInReturn) {
            return "{result}";
        }
        if (!returnsEarly()) {
            return "(Object[]) result";
        }
        // The script's own object is last in the list made for it.
        return "result instanceof Object[] && ((Object[]) result).length > 1\n"
                + "                    && ((Object[]) result)[((Object[]) result).length - 1] instanceof " + scriptClass + "\n"
                + "                    ? (Object[]) result : new Object[] {result}";
    }

    /// Whether a statement before the script's end may return from it.
    private boolean returnsEarly() {
        return indexOfWord(code(statements.toString()), "return", 0) >= 0;
    }

    private StringBuilder header(String name) {
        return new StringBuilder("import com.codename1.system.Lifecycle;\n").append(imports)
                .append("\npublic class ").append(name).append(" extends Lifecycle {\n");
    }

    private static final String SHOW_FIRST =
            "\n    /** Shows the first form, or the first component, of these unless a form is showing. */\n"
            + "    private static void showFirst(Object... values) {\n"
            + "        if (com.codename1.ui.Display.getInstance().getCurrent() != null) {\n"
            + "            return;\n"
            + "        }\n"
            + "        for (Object value : values) {\n"
            + "            if (value instanceof com.codename1.ui.Form) {\n"
            + "                showResult(value);\n"
            + "                return;\n"
            + "            }\n"
            + "        }\n"
            + "        for (Object value : values) {\n"
            + "            if (value instanceof com.codename1.ui.Component) {\n"
            + "                showResult(value);\n"
            + "                return;\n"
            + "            }\n"
            + "        }\n"
            + "    }\n";

    /// What a script answers is shown whatever it showed before, as in the preview: a
    /// component of the form that is showing is taken out of it.
    private static String showResult(String title) {
        return "\n    /** Shows a form, or a component in a form of its own. False when it is neither. */\n"
                + "    private static boolean showResult(Object value) {\n"
                + "        if (!(value instanceof com.codename1.ui.Component)) {\n"
                + "            return false;\n"
                + "        }\n"
                + "        com.codename1.ui.Component component = (com.codename1.ui.Component) value;\n"
                + "        com.codename1.ui.Form form = component.getComponentForm();\n"
                + "        if (form != null && form == com.codename1.ui.Display.getInstance().getCurrent()\n"
                + "                && (component == form || component == form.getContentPane())) {\n"
                + "            return true;\n"
                + "        }\n"
                + "        if (component instanceof com.codename1.ui.Form) {\n"
                + "            form = (com.codename1.ui.Form) component;\n"
                + "        } else {\n"
                + "            component.remove();\n"
                + "            form = new com.codename1.ui.Form(\"" + title + "\", new com.codename1.ui.layouts.BorderLayout());\n"
                + "            form.add(com.codename1.ui.layouts.BorderLayout.CENTER, component);\n"
                + "        }\n"
                + "        form.show();\n"
                + "        return true;\n"
                + "    }\n";
    }

    private boolean mentions(String text) {
        return statements.indexOf(text) >= 0 || members.indexOf(text) >= 0 || types.indexOf(text) >= 0;
    }

    /// A file has one public class, the main one.
    private static String withoutPublic(ScriptPart type) {
        String code = code(type.getText());
        int at = indexOfWord(code, "public", 0);
        return at >= 0 && at < indexOfWord(code, type.getName(), 0)
                ? type.getText().substring(0, at) + type.getText().substring(at + "public ".length()) : type.getText();
    }

    private static void append(StringBuilder out, ScriptPart part, String text, String indent) {
        String leading = part.getLeading().trim();
        int gap = part.getLeading().length() == 0 ? 0 : Util.split(part.getLeading(), "\n").length;
        if (part.getKind() == ScriptPart.Kind.TYPE || out.length() > 0 && (part.getKind() == ScriptPart.Kind.MEMBER
                || leading.length() == 0 && gap > 2)) {
            out.append('\n');
        }
        if (leading.length() > 0) {
            out.append(indent(leading, indent));
        }
        out.append(indent(text, indent));
    }

    private static String indent(String text, String indent) {
        StringBuilder out = new StringBuilder();
        for (String line : Util.split(text, "\n")) {
            out.append(line.length() == 0 ? "" : indent).append(line).append('\n');
        }
        return out.toString();
    }

    private static String list(List<String> names) {
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            out.append(out.length() == 0 ? "" : ", ").append(name);
        }
        return out.toString();
    }

    /// Whether a class is an application: one that can be made and is a `Lifecycle`,
    /// directly or through a class beside it.
    private static boolean isLifecycle(ScriptPart type, List<ScriptPart> parts) {
        String code = code(type.getText());
        int isAbstract = indexOfWord(code, "abstract", 0);
        if (isAbstract >= 0 && isAbstract < indexOfWord(code, type.getName(), 0)) {
            return false;
        }
        String parent = type.getSuperclass();
        for (int i = 0; i < parts.size() && parent != null; i++) {
            for (ScriptPart other : parts) {
                if (other.getKind() == ScriptPart.Kind.TYPE && parent.equals(other.getName())) {
                    parent = other.getSuperclass();
                    break;
                }
            }
        }
        return "Lifecycle".equals(parent);
    }

    private String log(String source) {
        return ownContext ? source : logToConsole(source);
    }

    /// Whether the script calls something of its own `ctx`: a variable or parameter of
    /// another type, or a lambda's.
    private static boolean declaresContext(String script) {
        String code = code(script);
        for (int at = indexOfWord(code, "ctx", 0); at >= 0; at = indexOfWord(code, "ctx", at + 3)) {
            int end = at;
            while (end > 0 && code.charAt(end - 1) <= ' ') {
                end--;
            }
            int start = end;
            while (start > 0 && isIdentifierPart(code.charAt(start - 1))) {
                start--;
            }
            String before = code.substring(start, end);
            if (end > 0 && (code.charAt(end - 1) == '>' && !code.startsWith("->", Math.max(0, end - 2))
                    || code.charAt(end - 1) == ']')
                    || before.length() > 0 && !CONTEXT.equals(before)
                    && " return throw else do case yield assert instanceof new ".indexOf(" " + before + " ") < 0) {
                return true;
            }
            int next = at + 3;
            while (next < code.length() && (isIdentifierPart(code.charAt(next)) || code.charAt(next) <= ' '
                    || code.charAt(next) == ',')) {
                next++;
            }
            if (next < code.length() && code.charAt(next) == ')') {
                next = skipSpace(code, next + 1);
            }
            if (code.startsWith("->", next)) {
                return true;
            }
        }
        return false;
    }

    /// The name, numbered until the script does not have it.
    private static String unused(String name, String script) {
        String out = name;
        for (int i = 2; script.indexOf(out) >= 0; i++) {
            out = name + i;
        }
        return out;
    }

    private static int skipSpace(String text, int from) {
        int at = from;
        while (at < text.length() && text.charAt(at) <= ' ') {
            at++;
        }
        return at;
    }

    /// What a script logs through `ctx` goes to the application's log.
    private static String logToConsole(String source) {
        String code = code(source);
        StringBuilder out = new StringBuilder();
        int from = 0;
        for (int at = indexOfWord(code, "ctx", 0); at >= 0; at = indexOfWord(code, "ctx", at + 3)) {
            if (code.startsWith(".log(", at + 3) && !isMember(code, at)) {
                out.append(source.substring(from, at)).append("com.codename1.io.Log.p");
                from = at + "ctx.log".length();
            }
        }
        return out.append(source.substring(from)).toString();
    }

    /// Whether the name at `at` is a member of something: `a.ctx`.
    private static boolean isMember(String code, int at) {
        int before = at - 1;
        while (before >= 0 && code.charAt(before) <= ' ') {
            before--;
        }
        return before >= 0 && code.charAt(before) == '.';
    }

    private static boolean usesContext(String source) {
        String code = code(source);
        return indexOfWord(code, "ctx", 0) >= 0 || indexOfWord(code, CONTEXT, 0) >= 0;
    }

    /// The source with blanks for its comments and for what its literals say, each
    /// character where it was.
    static String code(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            char ch = source.charAt(i);
            int end;
            if (source.startsWith("//", i)) {
                end = source.indexOf('\n', i);
            } else if (source.startsWith("/*", i)) {
                end = after(source, "*/", i + 2);
            } else if (source.startsWith("\"\"\"", i)) {
                end = after(source, "\"\"\"", i + 3);
            } else if (ch == '"' || ch == '\'') {
                end = after(source, String.valueOf(ch), i + 1);
            } else {
                out.append(ch);
                i++;
                continue;
            }
            for (end = end < 0 ? source.length() : end; i < end; i++) {
                out.append(source.charAt(i) == '\n' ? '\n' : ' ');
            }
        }
        return out.toString();
    }

    /// Where the text after `close` begins, or -1; a backslash hides what follows it.
    private static int after(String source, String close, int from) {
        for (int i = from; i < source.length(); i++) {
            if (source.charAt(i) == '\n' && close.length() == 1) {
                // A literal that is still being typed: it is not longer than its line.
                return i;
            }
            if (source.startsWith(close, i)) {
                return i + close.length();
            }
            if (source.charAt(i) == '\\' && close.charAt(0) != '*'
                    && (close.length() > 1 || !source.startsWith("\n", i + 1))) {
                i++;
            }
        }
        return -1;
    }

    static int indexOfWord(String text, String word, int from) {
        int pos = word.length() == 0 ? -1 : text.indexOf(word, from);
        while (pos >= 0) {
            int after = pos + word.length();
            if ((pos == 0 || !isIdentifierPart(text.charAt(pos - 1)))
                    && (after >= text.length() || !isIdentifierPart(text.charAt(after)))) {
                return pos;
            }
            pos = text.indexOf(word, pos + 1);
        }
        return -1;
    }

    private static boolean isIdentifierPart(char ch) {
        return ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || ch == '_' || ch == '$';
    }
}
