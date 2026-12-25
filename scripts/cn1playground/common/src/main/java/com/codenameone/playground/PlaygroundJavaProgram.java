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
            + "import com.codename1.ui.util.Resources;\n\n"
            + "/** The {@code ctx} of a program written in the Playground. */\n"
            + "public final class PlaygroundContext {\n"
            + "    public static final PlaygroundContext ctx = new PlaygroundContext();\n\n"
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
            + "        return getHostForm() == null ? new Container() : getHostForm().getContentPane();\n"
            + "    }\n\n"
            + "    public void refreshPreview() {\n"
            + "        getPreviewRoot().revalidate();\n"
            + "    }\n\n"
            + "    public void clearPreview() {\n"
            + "        getPreviewRoot().removeAll();\n"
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
    private static final String TAKEN = " init start stop destroy runApp showFirst runProgram ";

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
    private boolean shows;
    private boolean apart;

    private PlaygroundJavaProgram(List<ScriptPart> parts) {
        this(null, null);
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
                    if (form == null && !part.getLocals().isEmpty() && "Form".equals(part.getLocalType())) {
                        form = part.getLocals().get(0);
                    }
                    endsInReturn = part.getKind() == ScriptPart.Kind.RETURN;
                    returns |= endsInReturn;
                    shows |= isShow(part.getText());
                    break;
            }
        }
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
        boolean onlyTypes = true;
        String lifecycle = null;
        String mainClass = name;
        for (ScriptPart part : parts) {
            onlyTypes &= part.getKind() == ScriptPart.Kind.IMPORT || part.getKind() == ScriptPart.Kind.TYPE;
            if (part.getKind() == ScriptPart.Kind.TYPE) {
                if (lifecycle == null && "Lifecycle".equals(part.getSuperclass())) {
                    lifecycle = part.getName();
                }
                if (name.equals(part.getName())) {
                    mainClass = "PlaygroundApp";
                }
            }
        }
        if (onlyTypes && lifecycle != null) {
            StringBuilder out = new StringBuilder(pkg);
            for (ScriptPart part : parts) {
                append(out, part, lifecycle.equals(part.getName()) || part.getKind() == ScriptPart.Kind.IMPORT
                        ? part.getText() : withoutPublic(part), "");
            }
            String source = logToConsole(out.toString());
            if (usesContext(source)) {
                source = pkg + CONTEXT_IMPORT + source.substring(pkg.length());
            }
            return new PlaygroundJavaProgram(lifecycle, PlaygroundRunner.addMissingImports(lifecycle, source));
        }
        PlaygroundJavaProgram program = new PlaygroundJavaProgram(parts);
        String call = PlaygroundRunner.entryCall(script);
        String apart = null;
        if (call == null && !program.returns && !program.apart) {
            String plain = PlaygroundRunner.addMissingImports(mainClass, logToConsole(pkg + program.mainClass(mainClass)));
            if (!usesContext(plain) && PlaygroundRunner.compiles(mainClass, plain)) {
                return new PlaygroundJavaProgram(mainClass, plain);
            }
            apart = usesContext(plain) ? null : plain;
        }
        // It throws a checked exception, returns, uses ctx or has an entry of its own.
        String source = PlaygroundRunner.addMissingImports(mainClass,
                pkg + program.launcher(mainClass, call, onlyTypes));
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
        boolean showFirst = false;
        if (value != null) {
            out.append("        showFirst(").append(value).append(");\n");
            showFirst = true;
        } else if (!shows && form != null && !mentions(".show()")) {
            out.append("        ").append(form).append(".show();\n");
        } else if (!shows && !locals.isEmpty()) {
            out.append("        showFirst(").append(list(locals)).append(");\n");
            showFirst = true;
        }
        out.append("    }\n");
        if (showFirst) {
            out.append(showFirst(name));
        }
        return out.append("}\n").append(types).toString();
    }

    /// The script in a class of its own, entered as the Playground does.
    private String launcher(String name, String call, boolean onlyTypes) {
        String body = logToConsole(members + "\n" + statements + "\n" + (value == null ? "" : value));
        boolean ctx = usesContext(body) || usesContext(logToConsole(types.toString())) || usesContext(imports.toString());
        StringBuilder out = header(name);
        if (ctx) {
            // The Playground gives the name to all of a script, its methods and classes included.
            out.insert(0, CONTEXT_IMPORT);
        }
        out.append("    @Override\n    public void runApp() {\n"
                + "        try {\n"
                + "            Object result = runProgram();\n"
                + "            showFirst(result instanceof Object[] ? (Object[]) result : new Object[] {result});\n"
                + "        } catch (Throwable t) {\n"
                + "            com.codename1.io.Log.e(t);\n"
                + "        }\n"
                + "    }\n\n"
                + "    private static Object runProgram() throws Throwable {\n");
        if (!onlyTypes) {
            out.append("        PlaygroundProgram script = new PlaygroundProgram();\n");
            out.append("        Object values = script.runPlaygroundScript();\n");
        }
        out.append(call == null ? onlyTypes ? "        return null;\n" : "        return values;\n"
                : ctx ? call : StringUtil.replaceAll(call, "(Object) ctx", "(Object) null"));
        out.append("    }\n").append(showFirst(name)).append("}\n");
        if (!onlyTypes) {
            out.append("\nclass PlaygroundProgram {\n").append(logToConsole(members.toString()));
            if (members.length() > 0) {
                out.append('\n');
            }
            out.append("    Object runPlaygroundScript() throws Throwable {\n")
                    .append(logToConsole(statements.toString()));
            if (!endsInReturn) {
                out.append("        return new Object[] {").append(value != null ? logToConsole(value) : list(locals))
                        .append("};\n");
            }
            out.append("    }\n}\n");
        }
        return out.append(logToConsole(types.toString())).toString();
    }

    private StringBuilder header(String name) {
        return new StringBuilder("import com.codename1.system.Lifecycle;\n").append(imports)
                .append("\npublic class ").append(name).append(" extends Lifecycle {\n");
    }

    private static String showFirst(String title) {
        return "\n    /** Shows the first form, or the first component, of these unless a form is showing. */\n"
                + "    private static void showFirst(Object... values) {\n"
                + "        if (com.codename1.ui.Display.getInstance().getCurrent() != null) {\n"
                + "            return;\n"
                + "        }\n"
                + "        for (Object value : values) {\n"
                + "            if (value instanceof com.codename1.ui.Form) {\n"
                + "                ((com.codename1.ui.Form) value).show();\n"
                + "                return;\n"
                + "            }\n"
                + "        }\n"
                + "        for (Object value : values) {\n"
                + "            if (value instanceof com.codename1.ui.Component) {\n"
                + "                com.codename1.ui.Component component = (com.codename1.ui.Component) value;\n"
                + "                component.remove();\n"
                + "                com.codename1.ui.Form form = new com.codename1.ui.Form(\"" + title + "\",\n"
                + "                        new com.codename1.ui.layouts.BorderLayout());\n"
                + "                form.add(com.codename1.ui.layouts.BorderLayout.CENTER, component);\n"
                + "                form.show();\n"
                + "                return;\n"
                + "            }\n"
                + "        }\n"
                + "    }\n";
    }

    private boolean mentions(String text) {
        return statements.indexOf(text) >= 0 || members.indexOf(text) >= 0 || types.indexOf(text) >= 0;
    }

    /// `name.show();`, which runs whatever else the script does.
    private static boolean isShow(String text) {
        int end = text.indexOf(".show();");
        for (int i = 0; i < end; i++) {
            if (!isIdentifierPart(text.charAt(i))) {
                return false;
            }
        }
        return end > 0;
    }

    /// A file has one public class, the main one.
    private static String withoutPublic(ScriptPart type) {
        int at = indexOfWord(type.getText(), "public", 0);
        return at >= 0 && at < indexOfWord(type.getText(), type.getName(), 0)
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

    /// What a script logs through `ctx` goes to the application's log.
    private static String logToConsole(String source) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        for (int at = indexOfWord(source, "ctx", 0); at >= 0; at = indexOfWord(source, "ctx", at + 3)) {
            if (source.startsWith(".log(", at + 3)) {
                out.append(source.substring(from, at)).append("com.codename1.io.Log.p");
                from = at + "ctx.log".length();
            }
        }
        return out.append(source.substring(from)).toString();
    }

    private static boolean usesContext(String source) {
        return indexOfWord(source, "ctx", 0) >= 0 || indexOfWord(source, CONTEXT, 0) >= 0;
    }

    private static int indexOfWord(String text, String word, int from) {
        int pos = text.indexOf(word, from);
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
