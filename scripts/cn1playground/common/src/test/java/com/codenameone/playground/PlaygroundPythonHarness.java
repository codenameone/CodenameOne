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

import com.codename1.ui.Button;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/// Python in the Playground, on the JVM: every bundled Python sample runs, a program's
/// output arrives by line, and an error names the line of the Python source.
public final class PlaygroundPythonHarness {
    private static final List<String> FAILURES = new ArrayList<String>();

    private static final String STATEMENTS = "import contextlib\n"
            + "out = []\n"
            + "def gen(n):\n    i = 0\n    while True:\n        if i == n:\n            return\n"
            + "        yield i\n        i += 1\n"
            + "for v in gen(3):\n    out.append(v)\nelse:\n    pass\n"
            + "def kind(x):\n    match x:\n        case 1:\n            return 'one'\n        case _:\n            return 'many'\n"
            + "out.append(kind(1))\n"
            + "def guarded():\n    try:\n        raise ValueError('x')\n    except ValueError:\n        out.append('caught')\n"
            + "    finally:\n        out.append('final')\n"
            + "guarded()\n"
            + "class Point:\n    size = 2\n    def __init__(self, x):\n        self.x = x\n"
            + "    @property\n    def double(self):\n        return self.x * self.size\n"
            + "out.append(Point(3).double)\n"
            + "def outer():\n    n = 0\n    def inner():\n        nonlocal n\n        n += 3\n    inner()\n    return n\n"
            + "out.append(outer())\n"
            + "out.append([v * 2 for v in gen(3)])\n"
            + "@contextlib.contextmanager\ndef cm():\n    out.append('cm')\n    yield 5\n"
            + "with cm() as five:\n    out.append(five)\n"
            + "assert five == 5\n"
            + "def early(items):\n    for i in items:\n        while True:\n            if i > 0:\n                return 'ok'\n            break\n"
            + "    raise KeyError(items)\n"
            + "out.append(early([0, 1]))\n"
            + "total = 0\ndel five\nadd = lambda a, b=4: a + b\nout.append(add(5))\n"
            + "print('done', *out)\n";

    private PlaygroundPythonHarness() {
    }

    public static void main(String[] args) {
        try {
            runChecks();
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            FAILURES.add(t.toString());
        }
        System.out.println(FAILURES.isEmpty() ? "All Python checks passed." : "FAILURES: " + FAILURES);
        System.out.flush();
        // The EDT is not a daemon thread.
        System.exit(FAILURES.isEmpty() ? 0 : 1);
    }

    private static void runChecks() throws Exception {
        HarnessSupport.initDisplay();
        HarnessSupport.install();
        PlaygroundPython.loadNow();

        int samples = 0;
        for (PlaygroundExamples.Sample sample : PlaygroundExamples.SAMPLES) {
            if (sample.python != null) {
                samples++;
                PlaygroundRunner.RunResult result = run(sample.python, new ArrayList<String>());
                check(sample.title, result.getComponent() != null && errorLine(result) == 0,
                        HarnessSupport.summarize(result));
            }
        }
        check("there are Python samples", samples > 5, String.valueOf(samples));

        List<String> log = new ArrayList<String>();
        run("print('a', 1)\nprint('b', end='')\nprint('c')\nprint('d', end='')\n", log);
        check("print arrives by line", log.contains("a 1") && log.contains("bc") && log.contains("d"), log.toString());

        // Line tracking rewrites the generated Java; every kind of statement has to survive it.
        log.clear();
        run(STATEMENTS, log);
        check("every kind of statement runs", log.contains("done 0 1 2 one caught final 6 3 [0, 2, 4] cm 5 ok 9"),
                log.toString());

        // An exit handler that cannot even be printed takes neither the others nor the next program with it.
        log.clear();
        run("import atexit\natexit.register(print, 'old')\nclass Bad:\n    def __call__(self):\n        raise ValueError('call')\n"
                + "    def __repr__(self):\n        raise ValueError('repr')\natexit.register(Bad())\n", log);
        check("the other exit handlers run", log.contains("old"), log.toString());
        List<String> second = new ArrayList<String>();
        run("print('new')\n", second);
        check("a program runs only its own exit handlers", second.contains("new") && !second.contains("old"), second.toString());

        expectError("a syntax error", "x = 1\nif x\n    print(x)\n", 2);
        expectError("an exception in a function", "def pick(items, n):\n    return items[n]\n\n\npick([1], 3)\n", 2);
        expectError("an exception after a call returned", "def f():\n    return 1\n\nf()\nx = [1]\nx[4]\n", 6);
        expectError("a method that does not exist",
                "from java.com.codename1.ui import Label\nl = Label('x')\nl.noSuchMethod()\n", 3);
        // A handled exception is not where a later one was raised.
        expectError("an exception after a handled one",
                "def f():\n    raise ValueError('a')\ntry:\n    f()\nexcept ValueError:\n    pass\nraise KeyError('b')\n", 7);

        // An event calls a nested function after the one that made it has returned.
        expectError("an exception in a nested function",
                "def outer(items):\n    def go(e):\n        n = 4\n        return items[n]\n    return go\n\n"
                + "go = outer([1])\ngo(1)\n", 4);
        checkListenerLine();
        // The transpiler writes a nested function in several ways: by its arguments, what it
        // captures and whether it is typed, decorated, a generator or a method.
        String[] nested = {
            "    def go(e, *rest, **more):\n        return items[e]\n",
            "    def go(e, by=2):\n        n = by\n        return items[e + n]\n",
            "    def go(e: int) -> int:\n        n: int = e\n        return items[n]\n",
            "    @keep\n    def go(e):\n        return items[e]\n",
            "    class K:\n        def __call__(self, e):\n            return items[e]\n    go = K()\n",
            "    def go(e):\n        def deeper():\n            return items[e]\n        return deeper()\n",
            "    def go(e):\n        for i in each(e):\n            pass\n    def each(e):\n        yield items[e]\n",
            "    def go(e):\n        return items[e] if any(i > e for i in [9]) else 0\n",
            "    order = sorted([3, 1], key=lambda x: x * 2)\n    twice = (lambda x: x * 2, lambda x, y: x + y)\n"
                    + "    def go(e):\n        return items[e]\n",
            "    count = 0\n    def go(e):\n        nonlocal count\n        count += 1\n        return items[e]\n",
        };
        for (String function : nested) {
            String program = "def keep(f):\n    return f\ndef make(items):\n" + function + "    return go\n";
            // A generator is reported where it is read.
            int failing = program.indexOf("items[");
            failing = program.indexOf(" in each(") > 0 ? program.indexOf(" in each(") : failing;
            int line = 1;
            for (int at = 0; at < failing; at++) {
                line += program.charAt(at) == '\n' ? 1 : 0;
            }
            log.clear();
            run(program + "print('answer', make([1, 2, 3, 4])(1))\n", log);
            check("runs: " + function.trim(), log.toString().indexOf("answer") >= 0, log.toString());
            expectError(function.trim(), program + "go = make([1])\ngo(7)\n", line);
        }

        // What cleans up behind an exception does not take its place.
        expectError("an exception that a finally block sees",
                "def f(items):\n    try:\n        return items[3]\n    finally:\n        print('x')\nf([1])\n", 3);
        expectError("an exception that a finally block of the program sees",
                "items = [1]\ntry:\n    items[3]\nfinally:\n    print('x')\n", 3);
        expectError("an exception in a finally block",
                "items = [1]\ntry:\n    print('x')\nfinally:\n    items[3]\n", 5);
        expectError("an exception that a context manager sees",
                "from contextlib import contextmanager\n@contextmanager\ndef cm():\n    try:\n        yield 1\n"
                + "    finally:\n        print('done')\nitems = [1]\nwith cm() as c:\n    items[c + 5]\n", 10);
        log.clear();
        run("def add(a, b): return a + b\nsquare = lambda x: x * x\nclass C:\n    def m(self, x): return x * 2\n"
                + "print('sum', add(1, 2), square(3), C().m(2))\n", log);
        check("functions of one line run", log.contains("sum 3 9 4"), log.toString());
        expectError("what an application cannot have",
                "x = 1\nclass A:\n    def __getattribute__(self, name):\n        return name\nprint(A().b)\n", 2);
        expectError("a module an application cannot have", "import weakref\nprint(weakref)\n", 1);
        checkConformancePrograms();

        checkLanguageSwitch();
        checkDownloads();
    }

    /// Line tracking rewrites the Java the transpiler writes, which has many shapes: each of
    /// the transpiler's own test programs still compiles. They are not run here. They take
    /// minutes: `-Dplayground.python.part=1/4` compiles a quarter, for processes side by side.
    private static void checkConformancePrograms() throws Exception {
        File root = new File("").getAbsoluteFile();
        while (root != null && !new File(root, "maven/python-transpiler").isDirectory()) {
            root = root.getParentFile();
        }
        File[] programs = new File(root, "maven/python-transpiler/src/test/resources/conformance").listFiles();
        java.util.Arrays.sort(programs);
        String[] part = System.getProperty("playground.python.part", "1/1").split("/");
        int parts = Integer.parseInt(part[1]);
        int index = 0;
        int compiled = 0;
        for (File program : programs) {
            if (program.getName().endsWith(".py") && index++ % parts == Integer.parseInt(part[0]) - 1) {
                try {
                    PlaygroundPython.compile(new String(Files.readAllBytes(program.toPath()), "UTF-8"));
                    compiled++;
                } catch (PlaygroundRunner.CompileFailure e) {
                    // Some hold what no application build takes, and are there for that.
                    String message = e.diagnostics.get(0).message;
                    boolean refused = message.startsWith("Not supported in an application: ");
                    check(program.getName() + (refused ? " is refused" : " compiles"), refused, message);
                }
            }
        }
        check("the transpiler's test programs compile", compiled * parts > 250, compiled + " programs");
    }

    /// A listener runs after the program has, so nothing but its own code can say where it failed.
    private static void checkListenerLine() {
        PlaygroundRunner.RunResult result = run("from java.com.codename1.ui import Button, Form\n"
                + "def build(items):\n    f = Form('Listener')\n    b = Button('Go')\n"
                + "    def go(e):\n        return items[4]\n    b.addActionListener(go)\n    f.add(b)\n    return f\n"
                + "def start():\n    return build([1])\n", new ArrayList<String>());
        int[] line = {-1};
        Display.getInstance().callSeriallyAndWait(() -> {
            Button button = (Button) ((Form) result.getComponent()).getContentPane().getComponentAt(0);
            for (Object listener : button.getListeners()) {
                try {
                    ((ActionListener) listener).actionPerformed(new ActionEvent(button));
                } catch (RuntimeException e) {
                    line[0] = PlaygroundPythonLine.of(e);
                }
            }
        });
        check("a listener's exception is reported at line 6", line[0] == 6, String.valueOf(line[0]));
    }

    /// A look at the other language keeps the program on both sides; a sample nobody
    /// changed is shown in the language picked.
    private static void checkLanguageSwitch() {
        PlaygroundLanguage java = PlaygroundLanguage.JAVA;
        PlaygroundLanguage python = PlaygroundLanguage.PYTHON;
        String welcome = PlaygroundExamples.defaultScript(java);
        PlaygroundStateStore.saveCurrentState(python, "mine = 1\n", "", "");
        PlaygroundStateStore.saveCurrentState(java, welcome, "", "");
        check("a program survives a look at the other language",
                "mine = 1\n".equals(PlaygroundStateStore.scriptAfterSwitch(welcome, java, python)), "replaced by a sample");
        PlaygroundStateStore.pushHistory("42", java);
        int both = PlaygroundStateStore.pushHistory("42", python).size();
        check("history keeps a script of each language",
                PlaygroundStateStore.loadHistory().get(0).language == python, "one entry");
        check("history keeps it once", PlaygroundStateStore.pushHistory("42", java).size() == both, "twice");
        for (PlaygroundExamples.Sample sample : PlaygroundExamples.SAMPLES) {
            if (sample.python != null && sample.script != null) {
                PlaygroundStateStore.saveCurrentState(python, sample.python, "", "");
                check(sample.title + " is shown in the other language", sample.script.equals(
                        PlaygroundStateStore.scriptAfterSwitch(sample.python, python, java)), "another script");
            }
        }
    }

    /// An application shows nothing by itself: the downloaded program has to show what
    /// the preview found.
    private static void checkDownloads() throws Exception {
        for (PlaygroundExamples.Sample sample : PlaygroundExamples.SAMPLES) {
            if (sample.python != null) {
                checkDownload(sample.title, sample.python, null);
            }
        }
        String imports = "from java.com.codename1.ui import Form, Label\n";
        checkDownload("a component", imports + "a = 1\nroot = Label('x')\n", "PlaygroundSnippet");
        checkDownload("a form nobody shows", imports + "root = Label('x')\nf = Form('Mine')\nf.add(root)", "Mine");
        checkDownload("start() that returns a form",
                imports + "def start():\n    return Form('Started')\n", "Started");
        checkDownload("start() that builds a form",
                imports + "f = None\ndef start():\n    global f\n    f = Form('Global')\n", "Global");
        checkDownload("start() whose listener shows another form", imports + "from java.com.codename1.ui import Button\n"
                + "def start():\n    form = Form('First')\n    def go(e):\n        d = Form('Second')\n        d.show()\n"
                + "    b = Button('Go')\n    b.addActionListener(go)\n    form.add(b)\n    # form.show()\n    return form\n",
                "First");
        checkDownload("start () that returns a form", imports + "def start ():\n    return Form('Spaced')\n", "Spaced");
        checkDownload("start() that returns a component beside a form",
                imports + "unused = Form('Unused')\ndef start():\n    return Label('Result')\n", "PlaygroundSnippet");
        checkDownload("start() that shows one form and returns another", imports
                + "def start():\n    first = Form('First')\n    first.show()\n    return Form('Result')\n", "Result");
        checkDownload("show() in a text", imports + "f = Form('Wanted')\ntext = \"\"\"\nf.show()\ndef start():\n\"\"\"\n", "Wanted");
        checkDownload("show() that may not run", imports + "f = Form('Maybe')\nif not f: f.show()\n", "Maybe");
        checkDownload("start that is a lambda", imports + "start = lambda: Form('Lambda')\n", "Lambda");
        checkDownload("start that is another function", imports + "def go():\n    return Form('Other')\nstart = go\n", "Other");
        checkDownload("start() in a condition", imports + "if Form:\n    def start():\n        return Form('If')\n", "If");
        checkDownload("a number called start", imports + "start = 5\nf = Form('Number')\n", "Number");
        checkDownload("a method called start", imports + "class A:\n    def start(self):\n        return None\nf = Form('Method')\n",
                "Method");
        checkDownload("something else that is shown", imports + "class S:\n    def show(self):\n        pass\n"
                + "f = Form('Form')\ns = S()\ns.show()\n", "Form");
        checkDownload("names of builtins", imports + "list = [1]\nisinstance = 3\n"
                + "builtins = 2\nf = Form('Names')\n", "Names");
        checkDownload("names of builtins and start", imports + "callable = 3\nstart = lambda: Form('Both')\n", "Both");
        checkDownload("a form class", imports + "class Mine(Form):\n    pass\nm = Mine('Mine')\ng = Form('Plain')\n", "Mine");
        checkDownload("start() that returns a form class", imports + "class Mine(Form):\n    pass\ndef start():\n    return Mine('Own')\n",
                "Own");
        checkDownload("start() that returns early", imports + "f = Form('Early')\ndef start():\n    g = Form('Late')\n"
                + "    if f:\n        return\n    g.show()\n", "Early");
        checkDownload("start() that returns on one line", imports + "def start():\n    a = Form('A')\n    b = Form('B')\n"
                + "    a.show()\n    if a: return(b)\n", "B");
        checkDownload("start() that names another form the same", imports + "def start():\n    a = Form('A')\n    a.show()\n"
                + "    a = Form('B')\n    return a\n", "B");
        checkDownload("start() that returns a component of the form it shows", imports + "def start():\n    form = Form('Parent')\n"
                + "    child = Label('Child')\n    form.add(child)\n    form.show()\n    return child\n", "PlaygroundSnippet");
        checkDownload("start() whose function sets another form", imports + "def start():\n    f = Form('A')\n    f.show()\n"
                + "    def replace():\n        nonlocal f\n        f = Form('B')\n    replace()\n    return f\n", "B");
        checkDownload("start() whose global another function sets", imports + "f = None\ndef replace():\n    global f\n"
                + "    f = Form('B')\ndef start():\n    global f\n    f = Form('A')\n    f.show()\n    replace()\n    return f\n", "B");
        checkDownload("start() that calls itself", imports + "def start(n=2):\n    if n > 0:\n        return start(n - 1)\n"
                + "    return Form('Level ' + str(n))\n", "Level 0");
        checkDownload("start() that calls itself by name", imports + "def start(*, title='A'):\n    if title == 'A':\n"
                + "        f = start(title='B')\n        assert f.getTitle() == 'B'\n        return f\n    return Form(title)\n", "B");
        checkDownload("a globals of its own", imports + "globals = 1\nf = Form('Wanted')\n", "Wanted");
        checkDownload("a globals of its own and start", imports + "globals = 1\nstart = lambda: Form('Kept')\n", "Kept");
        checkDownload("start set by a function", imports + "def setup():\n    global start\n    start = lambda: Form('Set')\n"
                + "setup()\nf = Form('F')\n", "Set");
        PlaygroundRunner.RunResult mine = run(imports + "class Mine(Form):\n    pass\nm = Mine('Mine')\ng = Form('Plain')\n",
                new ArrayList<String>());
        check("a form class is previewed", mine.getComponent() instanceof Form
                && "Mine".equals(((Form) mine.getComponent()).getTitle()), HarnessSupport.summarize(mine));
        String returnsShown = imports + "def start():\n    f = Form('Shown')\n    f.show()\n    return f\n";
        check("start() that returns what it shows is downloaded as written", returnsShown.equals(new String(
                new PlaygroundProjectExporter().projectFiles(returnsShown, PlaygroundLanguage.PYTHON, "").get("src/main.py"),
                "UTF-8")), "changed");
        checkDownload("names the download uses", imports + "def start_program():\n    return Form('Names')\n"
                + "def show_first():\n    return start_program()\ndef start():\n    return show_first()\n", "Names");
        String shows = imports + "f = Form('Shown')\nf.show()\n";
        check("a program that shows its form is downloaded as written", shows.equals(new String(
                new PlaygroundProjectExporter().projectFiles(shows, PlaygroundLanguage.PYTHON, "").get("src/main.py"),
                "UTF-8")), "changed");
        check("the drawing helper is downloaded with its user", new PlaygroundProjectExporter().projectFiles(
                PlaygroundPythonExamples.BOUNCING_BALLS, PlaygroundLanguage.PYTHON, "")
                .containsKey("java/com/codenameone/playground/GameScripting.java"), "missing");
    }

    private static void checkDownload(String name, String script, String title) throws Exception {
        String main = new String(new PlaygroundProjectExporter().projectFiles(script, PlaygroundLanguage.PYTHON, "")
                .get("src/main.py"), "UTF-8");
        // An application starts with nothing showing; this harness has a form up already.
        String current = "Display.getInstance().getCurrent()";
        check(name + " asks for the current form only when it does not show one",
                main.equals(script) != main.contains(current), main);
        main = main.replace(current, "PlaygroundContext.getActive().getShownForm()").replace(
                "import Component, Display, Form\n",
                "import Component, Display, Form\n    from java.com.codenameone.playground import PlaygroundContext\n");
        final String program = main;
        PlaygroundContext context = HarnessSupport.context(new ArrayList<String>());
        PlaygroundRunner.RunResult[] result = new PlaygroundRunner.RunResult[1];
        Display.getInstance().callSeriallyAndWait(
                () -> result[0] = new PlaygroundRunner().run(program, PlaygroundLanguage.PYTHON, context));
        // Not what the runner picked: what the program itself showed.
        Form shown = context.getShownForm();
        check(name + ", downloaded, shows a form", errorLine(result[0]) == 0 && shown != null
                && (title == null || title.equals(shown.getTitle())), HarnessSupport.summarize(result[0]));
    }

    private static void expectError(String name, String script, int line) {
        PlaygroundRunner.RunResult result = run(script, new ArrayList<String>());
        check(name + " is reported at line " + line, errorLine(result) == line, HarnessSupport.summarize(result));
    }

    private static PlaygroundRunner.RunResult run(String script, List<String> log) {
        PlaygroundContext context = HarnessSupport.context(log);
        PlaygroundRunner.RunResult[] result = new PlaygroundRunner.RunResult[1];
        Display.getInstance().callSeriallyAndWait(
                () -> result[0] = new PlaygroundRunner().run(script, PlaygroundLanguage.PYTHON, context));
        return result[0];
    }

    private static int errorLine(PlaygroundRunner.RunResult result) {
        for (PlaygroundRunner.Diagnostic d : result.getDiagnostics()) {
            if ("error".equals(d.severity)) {
                return d.line;
            }
        }
        return 0;
    }

    private static void check(String name, boolean ok, String detail) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + name + (ok ? "" : " -- " + detail));
        if (!ok) {
            FAILURES.add(name);
        }
    }
}
