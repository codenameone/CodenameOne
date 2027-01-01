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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// First-pass translator from a single three.js module to a Codename One
/// `com.codename1.gpu.scene` class. It does the mechanical part of a port --
/// names, constructors, option objects, float literals, the animation loop,
/// the renderer and resize boilerplate -- and marks everything that needs a
/// decision with `// TODO(three-port): ...`, keyed to the parity table
/// (`references/three-parity.md`) so a planned or unsupported API is named
/// with its workaround.
///
/// ```
/// java tools/ThreeToCn1.java scene.js com.example.MyScene > common/src/main/java/com/example/MyScene.java
/// ```
///
/// The output compiles in most cases once the TODOs are resolved; it is a
/// draft for an agent or developer to finish, not a finished port. The TODO
/// count goes to stderr. Exit status: 0 with no TODOs, 1 with TODOs, 2 on a
/// usage error.
public class ThreeToCn1 {
    private static final Map<String, String[]> PARITY = new LinkedHashMap<>();

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("usage: java tools/ThreeToCn1.java <scene.js> [fully.qualified.ClassName]");
            System.exit(2);
        }
        Path in = Paths.get(args[0]);
        String fqcn = args.length > 1 ? args[1] : "ThreeScene";
        loadParity();
        String js = new String(Files.readAllBytes(in), StandardCharsets.UTF_8);
        String out = translate(js, fqcn);
        System.out.print(out);
        int todo = count(out, "TODO(three-port)");
        System.err.println(todo == 0 ? "ThreeToCn1: no TODOs" : "ThreeToCn1: " + todo + " TODO(three-port) markers to resolve");
        System.exit(todo == 0 ? 0 : 1);
    }

    /// Reads `references/three-parity.md` next to this tool's directory.
    private static void loadParity() {
        Path[] candidates = {Paths.get("tools", "..", "references", "three-parity.md"),
            Paths.get("references", "three-parity.md"), Paths.get("..", "references", "three-parity.md")};
        String self = System.getProperty("jdk.launcher.sourcefile");
        List<Path> all = new ArrayList<>();
        if (self != null) {
            Path p = Paths.get(self).toAbsolutePath().getParent();
            if (p != null && p.getParent() != null) {
                all.add(p.getParent().resolve("references").resolve("three-parity.md"));
            }
        }
        for (Path c : candidates) {
            all.add(c);
        }
        for (Path p : all) {
            if (Files.isRegularFile(p)) {
                try {
                    for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                        Matcher m = Pattern.compile("^\\| `([^`]+)` \\| (?:`([^`]*)`)? ?\\| (\\w+) \\| (.*) \\|$").matcher(line);
                        if (m.find()) {
                            PARITY.put(m.group(1), new String[]{m.group(2) == null ? "" : m.group(2), m.group(3), m.group(4)});
                        }
                    }
                } catch (IOException ignored) {
                    // fall through to the next candidate
                }
                if (!PARITY.isEmpty()) {
                    return;
                }
            }
        }
        System.err.println("ThreeToCn1: references/three-parity.md not found; planned/unsupported APIs will not be flagged");
    }

    static String translate(String js, String fqcn) {
        String pkg = fqcn.contains(".") ? fqcn.substring(0, fqcn.lastIndexOf('.')) : null;
        String cls = fqcn.substring(fqcn.lastIndexOf('.') + 1);
        String s = js.replace("\r\n", "\n");
        // JavaScript strings in single quotes are Java strings.
        s = singleToDoubleQuotes(s);
        // The view sizes itself; an aspect of 0 follows it, and a resize
        // handler's camera.aspect line has nothing left to do.
        s = s.replaceAll("(\\)[ \\t]*)\\w*camera\\.aspect\\s*=[^;\\n]*innerWidth[^;\\n]*;", "$1{ }");
        s = s.replaceAll("\\b\\w*camera\\.aspect\\s*=[^;\\n]*innerWidth[^;\\n]*;[ \\t]*", "");
        s = s.replaceAll("(?:window\\.)?innerWidth\\s*/\\s*(?:window\\.)?innerHeight", "0 /* the aspect follows the view */");
        s = s.replaceAll("(?m)^(\\s*)window\\.addEventListener\\s*\\(\\s*\"(resize)\"",
                "$1// TODO(three-port): delete this resize listener; the view resizes itself\n$1window.addEventListener(\"$2\"");
        s = s.replaceAll("(?m)^(\\s*)window\\.addEventListener\\s*\\(\\s*\"(pointermove|pointerdown|pointerup|click|mousemove)\"",
                "$1// TODO(three-port): pointer input is view.addPointerPressedListener / addPointerDraggedListener;"
                + " hover is an override of SceneView.pointerHover, see threejs-to-cn1.md\n$1window.addEventListener(\"$2\"");

        // Imports and module noise.
        s = s.replaceAll("(?m)^\\s*import\\s+[^;]*from\\s+['\"][^'\"]+['\"];?\\s*$", "");
        s = s.replaceAll("(?m)^\\s*export\\s+(default\\s+)?", "");
        s = s.replaceAll("\\bTHREE\\.", "");

        // Animation loop: function animate(...) { ... } becomes the view's loop.
        String loopBody = null;
        String loopParam = "time";
        Matcher fm = Pattern.compile("function\\s+(animate|render|tick|loop|update)\\s*\\(([^)]*)\\)\\s*\\{").matcher(s);
        if (fm.find()) {
            int open = fm.end() - 1;
            int close = matchBrace(s, open);
            if (close > open) {
                loopBody = s.substring(open + 1, close);
                if (!fm.group(2).trim().isEmpty()) {
                    loopParam = fm.group(2).split(",")[0].trim();
                }
                s = s.substring(0, fm.start()) + s.substring(close + 1);
                String name = fm.group(1);
                s = s.replaceAll("(?m)^\\s*" + name + "\\s*\\(\\s*\\)\\s*;?\\s*$", "");
                s = s.replaceAll("(?m)^\\s*renderer\\.setAnimationLoop\\s*\\(\\s*" + name + "\\s*\\)\\s*;?\\s*$", "");
            }
        }

        s = rewrite(s);

        StringBuilder out = new StringBuilder();
        if (pkg != null) {
            out.append("package ").append(pkg).append(";\n\n");
        }
        out.append("import com.codename1.gpu.scene.*;\n\n");
        out.append("/// Ported from three.js with tools/ThreeToCn1.java. See references/threejs-to-cn1.md.\n");
        out.append("public class ").append(cls).append(" {\n");
        out.append("    private static final float PI = (float) Math.PI;\n\n");
        out.append("    /// Builds the scene and returns the view that draws it; add it to a form.\n");
        out.append("    public static SceneView create() {\n");
        String body = s.trim();
        boolean hasView = body.contains("SceneView view = new SceneView(");
        for (String line : body.split("\n")) {
            out.append(line.isEmpty() ? "" : "        ").append(line.replaceAll("^\\s{0,4}", "")).append('\n');
        }
        if (!hasView) {
            out.append("\n        SceneView view = new SceneView(scene, camera);\n");
        }
        if (loopBody != null) {
            out.append("        view.setAnimationLoop(").append(loopParam.isEmpty() ? "time" : loopParam).append(" -> {\n");
            String lb = loopBody;
            if (!loopParam.isEmpty()) {
                // three.js passes milliseconds, the view passes seconds.
                lb = lb.replaceAll("\\b" + Pattern.quote(loopParam) + "\\s*/\\s*1000(\\.0*)?\\b", loopParam)
                        .replaceAll("\\b" + Pattern.quote(loopParam) + "\\s*\\*\\s*0?\\.001\\b", loopParam);
            }
            lb = rewrite(lb);
            // the view updates its own controls
            lb = lb.replaceAll("(?m)^.*\\bcontrols\\.update\\s*\\(\\s*\\).*$\\n?", "");
            for (String line : lb.trim().split("\n")) {
                out.append(line.isEmpty() ? "" : "            ").append(line.trim()).append('\n');
            }
            out.append("        });\n");
            if (!loopParam.isEmpty() && lb.matches("(?s).*\\b" + Pattern.quote(loopParam) + "\\b.*")) {
                out.append("        // ").append(loopParam).append(" is in seconds here (three.js passes milliseconds);"
                        + " divisions by 1000 were removed\n");
            }
        }
        out.append("        return view;\n");
        out.append("    }\n");
        out.append("}\n");
        return out.toString();
    }

    /// The rewrites shared by the module body and the animation loop.
    private static String rewrite(String s) {
        // Boilerplate with no Codename One counterpart, removed.
        s = s.replaceAll("(?m)^.*requestAnimationFrame\\s*\\(.*$\\n?", "");
        s = s.replaceAll("(?m)^.*\\.render\\s*\\(\\s*scene\\s*,\\s*camera\\s*\\).*$\\n?", "");
        s = s.replaceAll("(?m)^.*document\\.body\\.appendChild.*$\\n?", "");
        s = s.replaceAll("(?m)^.*renderer\\.setSize\\s*\\(.*$\\n?", "");
        s = s.replaceAll("(?m)^.*renderer\\.setPixelRatio\\s*\\(.*$\\n?", "");
        s = s.replaceAll("(?m)^.*renderer\\.shadowMap\\.\\w+.*$\\n?", "");
        s = s.replaceAll("(?m)^.*renderer\\.outputColorSpace.*$\\n?", "");
        s = s.replaceAll("(\\)[ \\t]*)\\w*camera\\.updateProjectionMatrix\\s*\\(\\s*\\)\\s*;", "$1{ }");
        s = s.replaceAll("\\b\\w*camera\\.updateProjectionMatrix\\s*\\(\\s*\\)\\s*;[ \\t]*(\\n)?", "");
        s = s.replaceAll("(\\)[ \\t]*)\\w*camera\\.aspect\\s*=[^;\\n]*innerWidth[^;\\n]*;", "$1{ }");
        s = s.replaceAll("\\b\\w*camera\\.aspect\\s*=[^;\\n]*innerWidth[^;\\n]*;[ \\t]*", "");
        s = removeCall(s, "window.addEventListener('resize'");
        s = removeCall(s, "window.addEventListener(\"resize\"");
        s = s.replaceAll("(?m)^.*new\\s+WebGLRenderer\\s*\\(.*$", "SceneView view = new SceneView(scene, camera); // three.js WebGLRenderer");
        s = s.replaceAll("window\\.innerWidth\\s*/\\s*window\\.innerHeight", "0");
        s = s.replaceAll("(?:const|let|var)\\s+(\\w+)\\s*=\\s*new\\s+OrbitControls\\s*\\(\\s*camera\\s*,[^)]*\\)", "OrbitControls $1 = view.enableOrbitControls()");

        // Controls other than OrbitControls: drop the DOM element, let the view
        // attach and update them.
        s = s.replaceAll("(?:const|let|var)\\s+(\\w+)\\s*=\\s*new\\s+(TrackballControls|FlyControls)\\s*\\(\\s*(\\w+)\\s*,[^)]*\\)",
                "$2 $1 = view.addControls(new $2($3))");
        s = s.replaceAll("(?:const|let|var)\\s+(\\w+)\\s*=\\s*new\\s+TransformControls\\s*\\(\\s*(\\w+)\\s*,[^)]*\\)",
                "TransformControls $1 = view.addControls(new TransformControls($2))");
        s = s.replaceAll("(new\\s+DragControls\\s*\\(\\s*)\\[([^\\]]*)\\]", "$1java.util.Arrays.asList($2)");
        s = s.replaceAll("(?:const|let|var)\\s+(\\w+)\\s*=\\s*new\\s+DragControls\\s*\\(\\s*([\\w.]+(?:\\([^)]*\\))?)\\s*,\\s*(\\w+)\\s*,[^)]*\\)",
                "DragControls $1 = view.addControls(new DragControls($2, $3))");
        s = s.replaceAll("\\.(background|environment)\\s*=\\s*(new\\s+CubeTextureLoader[^;]*\\))\\s*;",
                ".$1Image = $2.getImage();");
        s = s.replaceAll("new\\s+CubeTextureLoader\\s*\\(\\s*\\)\\s*\\.load\\s*\\(",
                "/* TODO(three-port): pass six Images or streams, px nx py ny pz nz */ CubeTextureLoader.load(");

        // renderer.setAnimationLoop((t) => { ... }) written inline: the view
        // runs the loop, passes seconds, and updates its own controls.
        java.util.regex.Matcher loop = Pattern.compile("\\b\\w+\\.setAnimationLoop\\s*\\(\\s*\\(?\\s*(\\w*)\\s*\\)?\\s*=>").matcher(s);
        if (loop.find()) {
            String p = loop.group(1);
            String rest = s.substring(loop.end());
            if (!p.isEmpty()) {
                rest = rest.replaceAll("\\b" + Pattern.quote(p) + "\\s*/\\s*1000(\\.0*)?\\b", p)
                        .replaceAll("\\b" + Pattern.quote(p) + "\\s*\\*\\s*0?\\.001\\b", p);
            }
            rest = rest.replaceAll("(?m)^.*\\bcontrols\\.update\\s*\\(\\s*\\).*$\\n?", "");
            String param = p.isEmpty() ? "time" : p;
            s = s.substring(0, loop.start()) + "// " + param + " is in seconds here (three.js passes milliseconds)\n"
                    + "view.setAnimationLoop(" + param + " =>" + rest;
        }

        // Renames.
        s = s.replaceAll("new\\s+Mesh\\s*\\(", "new MeshNode(");
        s = s.replaceAll("([\"'])#([0-9a-fA-F]{6})\\1", "0x$2");
        // A Color held in a variable keeps its methods (lerp, setHSL); one
        // passed straight to a field or constructor is just the int.
        s = s.replaceAll("\\b(?:const|let|var)\\s+(\\w+)\\s*=\\s*new\\s+Color\\s*\\(", "Color $1 = new Color(");
        s = s.replaceAll("(?<!= )new\\s+Color\\s*\\(\\s*(0x[0-9a-fA-F]+)\\s*\\)", "$1");
        // material.color.set(x) -> material.color = x (colors are int fields)
        s = s.replaceAll("\\.(color|emissive)\\.set(?:Hex)?\\s*\\(([^()]*)\\)", ".$1 = $2");
        // userData is a Map<String, Object>
        s = s.replaceAll("\\.userData\\.(\\w+)\\s*=(?!=)\\s*([^;]+);", ".userData.put(\"$1\", $2);");
        s = s.replaceAll("\\.userData\\.(?!put\\b|get\\b)(\\w+)\\b", ".userData.get(\"$1\") /* TODO(three-port): cast after an instanceof check */");
        // Renderer settings and the composer chain map to the scene.
        s = s.replaceAll("(?m)^(\\s*)\\w+\\.toneMapping\\s*=[^;]*;",
                "$1scene.environment = new com.codename1.gpu.Environment().setToneMapping(true); // ACES");
        s = s.replaceAll("(?m)^(\\s*)\\w+\\.(?:shadowMap\\.enabled|outputColorSpace|toneMappingExposure)\\s*=[^;]*;\\s*$",
                "$1// three.js renderer setting with nothing to set here");
        s = s.replaceAll("(?m)^(\\s*).*\\bnew\\s+EffectComposer\\b.*$",
                "$1scene.postProcessing = new com.codename1.gpu.PostProcess(); // the view draws the chain; no composer");
        s = s.replaceAll("(?m)^(\\s*)\\w+\\.addPass\\s*\\(\\s*new\\s+RenderPass\\b.*$", "");
        s = s.replaceAll("(?m)^(\\s*)\\w+\\.addPass\\s*\\(\\s*new\\s+UnrealBloomPass\\s*\\([^,]*\\([^)]*\\)\\s*,\\s*([^,]+),\\s*([^,]+),\\s*([^)]+)\\)\\s*\\)\\s*;",
                "$1scene.postProcessing.setBloom($4, $2); // threshold, strength; no radius ($3)");
        s = s.replaceAll("(?m)^(\\s*)\\w+\\.addPass\\s*\\(.*$",
                "$1// TODO(three-port): map this pass to a PostProcess setting, see three-parity.md\n$0");
        s = s.replaceAll("\\b\\w+\\.render\\s*\\(\\s*\\)\\s*;", "");
        // A JavaScript function left empty (a resize handler once its aspect
        // and setSize lines are gone) has nothing to port.
        s = s.replaceAll("(?m)^[ \\t]*function\\s+\\w+\\s*\\([^)]*\\)\\s*\\{\\s*\\}[ \\t]*\\n?", "");
        s = s.replaceAll("(?m)^(\\s*)(.*\\b(?:setAttribute|BufferAttribute)\\b.*)$",
                "$1// TODO(three-port): geometry.setPositions(float[]) / setNormals / setUvs / setIndex; no per-vertex colors\n$1$2");
        s = s.replaceAll("new\\s+Fog\\s*\\(\\s*([^,]+),\\s*([^,]+),\\s*([^)]+)\\)", "new FogExp2($1, 1.5f / ($3))");
        // three.js `a.copy(b)` writes b into a; here that is copyFrom, and
        // copy() with no argument is clone() for vectors, colors and quaternions.
        s = s.replaceAll("\\.copy\\s*\\(\\s*(?=[^)\\s])", ".copyFrom(");
        s = s.replaceAll("\\.clone\\s*\\(\\s*\\)",
                ".copy() /* TODO(three-port): copy() exists on vectors, Color and Quaternion; a mesh or material needs a new instance */");
        s = s.replaceAll("\\bMath\\.PI\\b", "PI");
        // The device's java.lang.Math has no atan2/asin/acos/atan/pow/exp/log;
        // com.codename1.util.MathUtil does.
        s = s.replaceAll("\\bMath\\.(atan2|atan|asin|acos|pow|exp|log)\\s*\\(", "(float) com.codename1.util.MathUtil.$1(");
        s = s.replaceAll("\\bMath\\.(sin|cos|tan|sqrt|abs|random|floor|ceil|hypot)\\s*\\(", "(float) Math.$1(");
        s = s.replaceAll("\\bMathUtils\\.degToRad\\s*\\(", "(float) Math.toRadians(");
        s = s.replaceAll("\\bnew\\s+Clock\\s*\\(\\s*\\)", "new Clock()");
        s = s.replaceAll("\\bperformance\\.now\\s*\\(\\s*\\)", "System.currentTimeMillis()");
        s = s.replaceAll("\\bconsole\\.log\\s*\\(", "com.codename1.io.Log.p(\"\" + ");

        // Option objects: new Foo({ a: 1, b: 2 }) -> new Foo() {{ a = 1; b = 2; }}
        s = optionObjects(s);

        // Declarations.
        s = declarations(s);
        // Arrow functions: (a) => { -> (a) -> {
        s = s.replace("=>", "->");
        s = s.replaceAll("===", "==").replaceAll("!==", "!=");
        // Float literals.
        s = floats(s);

        // Flag planned / unsupported APIs.
        s = flagParity(s);

        return s;
    }

    private static int matchBrace(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            } else {
                i = skipText(s, i);
            }
        }
        return -1;
    }

    /// The last character of the text or the comment that starts at i, or i when none does.
    private static int skipText(String s, int i) {
        char c = s.charAt(i);
        if (c == '/' && (s.startsWith("//", i) || s.startsWith("/*", i))) {
            int end = s.startsWith("//", i) ? s.indexOf('\n', i) : s.indexOf("*/", i + 2);
            return end < 0 ? s.length() - 1 : s.charAt(end) == '*' ? end + 1 : end;
        }
        if (c != '\'' && c != '"' && c != '`') {
            return i;
        }
        for (int j = i + 1; j < s.length() && (c == '`' || s.charAt(j) != '\n'); j++) {
            if (s.charAt(j) == '\\') {
                j++;
            } else if (s.charAt(j) == c) {
                return j;
            }
        }
        return i;
    }

    private static String removeCall(String s, String prefix) {
        int i = s.indexOf(prefix);
        while (i >= 0) {
            int open = s.indexOf('(', i);
            int depth = 0;
            int end = -1;
            for (int k = open; k < s.length(); k++) {
                if (s.charAt(k) == '(') {
                    depth++;
                } else if (s.charAt(k) == ')') {
                    depth--;
                    if (depth == 0) {
                        end = k;
                        break;
                    }
                } else {
                    k = skipText(s, k);
                }
            }
            if (end < 0) {
                break;
            }
            int stop = end + 1;
            while (stop < s.length() && (s.charAt(stop) == ';' || s.charAt(stop) == ' ')) {
                stop++;
            }
            s = s.substring(0, i) + "// resize handling is automatic in a SceneView" + s.substring(stop);
            i = s.indexOf(prefix);
        }
        return s;
    }

    private static String optionObjects(String s) {
        Pattern p = Pattern.compile("new\\s+(\\w+)\\s*\\(\\s*\\{");
        Matcher m = p.matcher(s);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find(last)) {
            int brace = m.end() - 1;
            int close = matchBrace(s, brace);
            if (close < 0) {
                break;
            }
            int paren = close + 1;
            while (paren < s.length() && Character.isWhitespace(s.charAt(paren))) {
                paren++;
            }
            if (paren >= s.length() || s.charAt(paren) != ')') {
                out.append(s, last, m.end());
                last = m.end();
                continue;
            }
            String body = s.substring(brace + 1, close);
            StringBuilder init = new StringBuilder();
            for (String prop : splitTopLevel(body)) {
                prop = prop.trim();
                if (prop.isEmpty()) {
                    continue;
                }
                int colon = prop.indexOf(':');
                if (colon < 0) {
                    init.append(prop).append(" = ").append(prop).append("; ");
                    continue;
                }
                String key = prop.substring(0, colon).trim().replaceAll("['\"]", "");
                String value = prop.substring(colon + 1).trim();
                value = value.replaceAll("^new\\s+Color\\s*\\(\\s*(0x[0-9a-fA-F]+)\\s*\\)$", "$1");
                if ("side".equals(key)) {
                    value = value.replace("DoubleSide", "SceneMaterial.DOUBLE_SIDE")
                            .replace("BackSide", "SceneMaterial.BACK_SIDE").replace("FrontSide", "SceneMaterial.FRONT_SIDE");
                } else if ("blending".equals(key)) {
                    key = "additive";
                    value = value.contains("Additive") ? "true" : "false";
                } else if ("map".equals(key) && value.contains("load(")) {
                    key = "mapImage";
                    value = "null /* TODO(three-port): load the image with Codename One: " + value.replace("*/", "") + " */";
                } else if ("vertexColors".equals(key)) {
                    init.append("/* TODO(three-port): no per-vertex colors; use an InstancedMesh with setColorAt, ")
                            .append("or one Points per color band, see threejs-to-cn1.md */ ");
                    continue;
                } else if ("flatShading".equals(key) || "envMap".equals(key)
                        || "specular".equals(key) || "sizeAttenuation".equals(key)
                        || "linewidth".equals(key)) {
                    init.append("/* TODO(three-port): ").append(key).append(" is not supported, see three-parity.md */ ");
                    continue;
                } else if ("roughnessMap".equals(key) || "metalnessMap".equals(key)) {
                    key = "metalnessRoughnessMap";
                }
                init.append(key).append(" = ").append(value).append("; ");
            }
            out.append(s, last, m.start());
            out.append("new ").append(m.group(1)).append("() {{ ").append(init).append("}}");
            last = paren + 1;
        }
        out.append(s.substring(last));
        return out.toString();
    }

    private static List<String> splitTopLevel(String body) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '(' || c == '{' || c == '[') {
                depth++;
            } else if (c == ')' || c == '}' || c == ']') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(body.substring(start, i));
                start = i + 1;
            } else {
                i = skipText(body, i);
            }
        }
        parts.add(body.substring(start));
        return parts;
    }

    private static String declarations(String s) {
        // Loop counters first, or the numeric rule below types them float.
        s = s.replaceAll("for\\s*\\(\\s*(?:let|var)\\s+(\\w+)\\s*=", "for (int $1 =");
        s = s.replaceAll("for\\s*\\(\\s*(?:const|let|var)\\s+(\\w+)\\s+of\\s+", "for (Object $1 : /* TODO(three-port): element type */ ");
        // Typed arrays are Java arrays; a JS array of objects is a List.
        s = s.replaceAll("new\\s+Float32Array\\s*\\(", "new float[");
        s = s.replaceAll("new\\s+(?:Uint16Array|Uint32Array|Int32Array)\\s*\\(", "new int[");
        s = s.replaceAll("(new (?:float|int)\\[[^()\\n]*(?:\\([^()\\n]*\\)[^()\\n]*)*)\\)", "$1]");
        s = s.replaceAll("(?:const|let|var)\\s+(\\w+)\\s*=\\s*new (float|int)\\[", "$2[] $1 = new $2[");
        s = s.replaceAll("\\.push\\s*\\(", ".add(");
        // const x = new Foo(...)  ->  Foo x = new Foo(...)
        s = s.replaceAll("\\b(?:const|let|var)\\s+(\\w+)\\s*=\\s*new\\s+(\\w+)\\b", "$2 $1 = new $2");
        // const x = 1.5 / -2 / expression with numbers only -> float
        s = s.replaceAll("\\bconst\\s+(\\w+)\\s*=\\s*(-?[0-9]+\\s*;)", "int $1 = $2");
        s = s.replaceAll("\\b(?:const|let|var)\\s+(\\w+)\\s*=\\s*(-?[0-9][0-9.]*\\s*;)", "float $1 = $2");
        s = s.replaceAll("\\b(?:const|let|var)\\s+(\\w+)\\s*=\\s*(true|false)\\s*;", "boolean $1 = $2;");
        s = s.replaceAll("\\b(?:const|let|var)\\s+(\\w+)\\s*=\\s*(['\"])", "String $1 = $2");
        s = s.replaceAll("\\b(?:const|let|var)\\s+(\\w+)\\s*=\\s*\\[\\s*\\]", "java.util.List<Object> $1 = new java.util.ArrayList<>()");
        // Arithmetic on numbers and Math calls is a float.
        s = s.replaceAll("\\b(?:const|let)\\s+(\\w+)\\s*=\\s*([-\\w.()*+/% ]*(?:\\d|Math\\.|PI)[-\\w.()*+/% ]*;)", "float $1 = $2");
        s = s.replaceAll("\\b(?:const|let)\\s+(\\w+)\\s*=", "Object $1 = /* TODO(three-port): give it its type */");
        return s;
    }

    private static String floats(String s) {
        // A decimal literal not already suffixed and not part of an identifier.
        return s.replaceAll("(?<![\\w.])(\\d+\\.\\d+|\\.\\d+)(?![\\w.])", "$1f")
                .replaceAll("(?<![\\w.])(\\d+)e(-?\\d+)(?![\\w.])", "$1e$2f");
    }

    private static String flagParity(String s) {
        StringBuilder out = new StringBuilder();
        for (String line : s.split("\n", -1)) {
            String note = null;
            Matcher m = Pattern.compile("new\\s+(\\w+)\\s*\\(").matcher(line);
            while (m.find()) {
                String[] row = PARITY.get(m.group(1));
                if (row != null && ("planned".equals(row[1]) || "unsupported".equals(row[1]))) {
                    String one = m.group(1) + " is " + row[1] + (row[2].isEmpty() ? "" : ": " + row[2]);
                    note = note == null ? one : note + "; " + one;
                }
            }
            out.append(line);
            if (note != null && !line.contains("TODO(three-port)")) {
                out.append(" // TODO(three-port): ").append(note);
            }
            out.append('\n');
        }
        String r = out.toString();
        return r.endsWith("\n") && !s.endsWith("\n") ? r.substring(0, r.length() - 1) : r;
    }

    private static int count(String s, String needle) {
        int n = 0;
        for (int i = s.indexOf(needle); i >= 0; i = s.indexOf(needle, i + 1)) {
            n++;
        }
        return n;
    }

    /// Rewrites JavaScript single-quoted strings as Java strings, leaving
    /// double-quoted strings, template literals and comments as they are and
    /// escaping a double quote inside a converted string.
    static String singleToDoubleQuotes(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                int e = s.indexOf('\n', i);
                e = e < 0 ? s.length() : e;
                out.append(s, i, e);
                i = e;
            } else if (c == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                int e = s.indexOf("*/", i + 2);
                e = e < 0 ? s.length() : e + 2;
                out.append(s, i, e);
                i = e;
            } else if (c == '"' || c == '`') {
                int e = i + 1;
                while (e < s.length() && s.charAt(e) != c && s.charAt(e) != '\n') {
                    e += s.charAt(e) == '\\' ? 2 : 1;
                }
                e = Math.min(s.length(), e + 1);
                out.append(c == '"' ? jsEscapes(s.substring(i, e)) : s.substring(i, e));
                i = e;
            } else if (c == '\'') {
                StringBuilder lit = new StringBuilder("\"");
                int e = i + 1;
                boolean closed = false;
                while (e < s.length() && s.charAt(e) != '\n') {
                    char d = s.charAt(e);
                    if (d == '\\' && e + 1 < s.length()) {
                        char n = s.charAt(e + 1);
                        e += 2;
                        if (n == '\'') {
                            lit.append('\'');
                        } else {
                            // other escapes go through jsEscapes below
                            lit.append('\\').append(n);
                        }
                        continue;
                    }
                    if (d == '\'') {
                        closed = true;
                        break;
                    }
                    lit.append(d == '"' ? "\\\"" : String.valueOf(d));
                    e++;
                }
                if (closed) {
                    out.append(jsEscapes(lit.append('"').toString()));
                    i = e + 1;
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /// JavaScript escapes Java lacks inside a double-quoted string:
    /// backslash-x HH and backslash-u {H..H} become backslash-u HHHH.
    static String jsEscapes(String lit) {
        StringBuilder b = new StringBuilder(lit.length());
        int i = 0;
        while (i < lit.length()) {
            char c = lit.charAt(i);
            if (c != '\\' || i + 1 >= lit.length()) {
                b.append(c);
                i++;
                continue;
            }
            char n = lit.charAt(i + 1);
            if (n == 'x') {
                if (isHex(lit, i + 2, i + 4)) {
                    b.append("\\u00").append(lit, i + 2, i + 4);
                    i += 4;
                } else {
                    // malformed in JavaScript too; keep it as visible text
                    b.append("\\\\x");
                    i += 2;
                }
            } else if (n == 'u' && i + 2 < lit.length() && lit.charAt(i + 2) == '{') {
                int close = lit.indexOf('}', i + 3);
                int len = close - (i + 3);
                if (close > 0 && len >= 1 && len <= 4 && isHex(lit, i + 3, close)) {
                    b.append("\\u");
                    for (int z = len; z < 4; z++) {
                        b.append('0');
                    }
                    b.append(lit, i + 3, close);
                    i = close + 1;
                } else if (close > 0 && len >= 5 && len <= 6 && isHex(lit, i + 3, close)) {
                    b.append("TODO(three-port): code point escape outside the BMP");
                    i = close + 1;
                } else {
                    b.append("\\\\u");
                    i += 2;
                }
            } else {
                b.append(c).append(n);
                i += 2;
            }
        }
        return b.toString();
    }

    private static boolean isHex(String s, int from, int to) {
        if (from >= to || to > s.length()) {
            return false;
        }
        for (int i = from; i < to; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }
}
