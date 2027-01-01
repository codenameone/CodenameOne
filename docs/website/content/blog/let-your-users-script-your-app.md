---
title: "Let Your Users Script Your App"
slug: let-your-users-script-your-app
url: /blog/let-your-users-script-your-app/
date: '2027-01-04'
author: Shai Almog
description: "Excel won because of VBA. Codename One apps can now run JavaScript and Python snippets that arrive at runtime, for macros, pricing rules and automations. Scripts see only the objects you hand them, with step limits, line numbers and a debugger."
feed_html: "<img src=\"https://www.codenameone.com/blog/let-your-users-script-your-app.jpg\" alt=\"Let your users script your app\" /> Run JavaScript and Python your users write, inside your app. No files, no network, no way out of the box you give them."
series: ["release-2027-01-01"]
---

![Let your users script your app](/blog/let-your-users-script-your-app.jpg)

Your biggest customer wants a discount from ten units up, except for the Denver branch, and only until March. Your second biggest wants something else.

You can add a settings screen with forty checkboxes. You can ship a release for each of them. Or you can do what Excel did with VBA and let them write the rule themselves.

Excel won because of VBA. Formulas were nothing new, Lotus 1-2-3 had them first. But with VBA, somebody in accounting could open an editor and make Excel do a thing Microsoft never thought of. People have run whole companies on those macros, and they'd never give them up.

Codename One apps can now do that. Your users write a few lines of JavaScript or Python, and your app runs them.

## A price rule your customer can edit

Here's a whole app around one rule:

{{< code-langs >}}
```java
import com.codename1.script.*;

Form form = new Form("Price rule", BoxLayout.y());
TextArea rule = new TextArea("discount = 0.1 if qty >= 10 else 0\n"
        + "round(price * qty * (1 - discount), 2)", 4, 40);
Label result = new Label("Press Run");
Button button = new Button("Run");
button.addActionListener(e -> {
    ScriptEngine engine = ScriptEngine.python();
    engine.setMaxSteps(50000);
    engine.set("price", 24.5);
    engine.set("qty", 12);
    try {
        result.setText("Total: " + engine.eval(rule.getText()));
    } catch (ScriptException err) {
        result.setText("Line " + err.getLine() + ": " + err.getMessage());
    }
    form.revalidate();
});
form.addAll(new Label("price = 24.5, qty = 12"), rule, button, result);
form.show();
```
```python
from java.com.codename1.script import ScriptEngine, ScriptException
from java.com.codename1.ui import Button, Form, Label, TextArea
from java.com.codename1.ui.layouts import BoxLayout

form = Form("Price rule", BoxLayout.y())
rule = TextArea("discount = 0.1 if qty >= 10 else 0\n"
                "round(price * qty * (1 - discount), 2)", 4, 40)
result = Label("Press Run")


def run(event):
    engine = ScriptEngine.python()
    engine.setMaxSteps(50000)
    engine.set("price", 24.5)
    engine.set("qty", 12)
    try:
        result.setText(f"Total: {engine.eval(rule.getText())}")
    except ScriptException as e:
        result.setText(f"Line {e.getLine()}: {e.getMessage()}")
    form.revalidate()


button = Button("Run")
button.addActionListener(run)
form.addAll(Label("price = 24.5, qty = 12"), rule, button, result)
form.show()
run(None)
```
{{< /code-langs >}}

![A price rule in a text area on a phone, with the total it calculated below](/blog/media-0101/script-rule.png)

**[Open it in the Playground](/playground/?lang=python&code=ZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEuc2NyaXB0IGltcG9ydCBTY3JpcHRFbmdpbmUsIFNjcmlwdEV4Y2VwdGlvbgpmcm9tIGphdmEuY29tLmNvZGVuYW1lMS51aSBpbXBvcnQgQnV0dG9uLCBGb3JtLCBMYWJlbCwgVGV4dEFyZWEKZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEudWkubGF5b3V0cyBpbXBvcnQgQm94TGF5b3V0Cgpmb3JtID0gRm9ybSgiUHJpY2UgcnVsZSIsIEJveExheW91dC55KCkpCnJ1bGUgPSBUZXh0QXJlYSgiZGlzY291bnQgPSAwLjEgaWYgcXR5ID49IDEwIGVsc2UgMFxuIgogICAgICAgICAgICAgICAgInJvdW5kKHByaWNlICogcXR5ICogKDEgLSBkaXNjb3VudCksIDIpIiwgNCwgNDApCnJlc3VsdCA9IExhYmVsKCJQcmVzcyBSdW4iKQoKCmRlZiBydW4oZXZlbnQpOgogICAgZW5naW5lID0gU2NyaXB0RW5naW5lLnB5dGhvbigpCiAgICBlbmdpbmUuc2V0TWF4U3RlcHMoNTAwMDApCiAgICBlbmdpbmUuc2V0KCJwcmljZSIsIDI0LjUpCiAgICBlbmdpbmUuc2V0KCJxdHkiLCAxMikKICAgIHRyeToKICAgICAgICByZXN1bHQuc2V0VGV4dChmIlRvdGFsOiB7ZW5naW5lLmV2YWwocnVsZS5nZXRUZXh0KCkpfSIpCiAgICBleGNlcHQgU2NyaXB0RXhjZXB0aW9uIGFzIGU6CiAgICAgICAgcmVzdWx0LnNldFRleHQoZiJMaW5lIHtlLmdldExpbmUoKX06IHtlLmdldE1lc3NhZ2UoKX0iKQogICAgZm9ybS5yZXZhbGlkYXRlKCkKCgpidXR0b24gPSBCdXR0b24oIlJ1biIpCmJ1dHRvbi5hZGRBY3Rpb25MaXN0ZW5lcihydW4pCmZvcm0uYWRkQWxsKExhYmVsKCJwcmljZSA9IDI0LjUsIHF0eSA9IDEyIiksIHJ1bGUsIGJ1dHRvbiwgcmVzdWx0KQpmb3JtLnNob3coKQpydW4oTm9uZSkK)**, change the discount, and press *Run*. Then break it on purpose and look at the error.

The rule is a string. Load it from your server, keep it in the user's account, or let them type it. You don't need an app update for the new discount, and you don't need a meeting.

## They see what you hand them

Running other people's code inside your app sounds like a terrible idea, and with most script engines it is. So here's what a script can't do, in the order an attacker would try it:

```python
from java.com.codename1.script import ScriptEngine, ScriptException
from java.com.codename1.ui import Label

engine = ScriptEngine.python()
engine.setMaxSteps(200000)

for source in ("while True: pass", "open('/etc/passwd')", "import os"):
    try:
        engine.eval(source)
    except ScriptException as e:
        print(f"Line {e.getLine()}: {e.getMessage()}")
label = Label("See the console below")
```

```text
Line 1: The script ran more than 200000 steps (line 1)
Line 1: NameError: name 'open' is not defined (line 1)
Line 1: ModuleNotFoundError: No module named 'os' (line 1)
```

An endless loop gets stopped. Files, the network and Java classes don't exist in there. Work hidden inside one call counts too: repeating a huge string or sorting a giant list uses up steps like any loop would.

When a script should reach something in your app, you decide what, name by name. Here a macro can read cells of a sheet and can't change them:

{{< code-langs >}}
```java
import com.codename1.script.*;

Map<String, Object> cells = new HashMap<>();
cells.put("A1", 42);
cells.put("A2", 8);

ScriptEngine engine = ScriptEngine.javascript();
engine.set("sheet", new ScriptObject() {
    public Object getMember(String name) {
        return "value".equals(name)
                ? (ScriptFunction) args -> cells.get(String.valueOf(args[0]))
                : null;
    }

    public boolean setMember(String name, Object value) {
        return false;
    }
});
new Label("Total: " + engine.eval("sheet.value('A1') + sheet.value('A2')"))
```
```python
from java.com.codename1.script import ScriptEngine, ScriptFunction, ScriptObject
from java.com.codename1.ui import Label

cells = {"A1": 42, "A2": 8}


class Value(ScriptFunction):
    def call(self, args):
        return cells.get(str(args[0]))


class Sheet(ScriptObject):
    def getMember(self, name):
        return Value() if name == "value" else None

    def setMember(self, name, value):
        return False


engine = ScriptEngine.javascript()
engine.set("sheet", Sheet())
total = engine.eval("sheet.value('A1') + sheet.value('A2')")
label = Label(f"Total: {total}")
```
{{< /code-langs >}}

`sheet.value` exists because you answered for it. Ask for `sheet.secret` and there's nothing there. Check the arguments of what you expose the way you'd check a web request, because that object is the door.

{{< mermaid >}}
flowchart LR
    A["Script from a user"] --> B["ScriptEngine, with a step limit"]
    B -->|"sheet.value('A1')"| C["Your ScriptObject"]
    C --> D["Your app's data"]
    B -.->|"no such name"| E["Files, network, Java classes"]
{{< /mermaid >}}

## An editor they won't hate

Somebody who writes three lines of Python twice a year needs help, and "Error" isn't help.

A syntax error carries its line, its column and the exact range of text, so you can underline it. `compile` checks the syntax without running anything, which is what you want while the user types.

There's a debugger too. Set a breakpoint, look at the variables, evaluate an expression, step:

```java {class="cn1-no-try"}
ScriptDebugger debugger = new ScriptDebugger();
debugger.setBreakpoint(3);
debugger.setListener((d, line) -> {
    Log.p("Stopped at line " + line + " in " + d.getFrameName(0));
    Log.p("Variables: " + d.getVariables(0, true));
    Log.p("total * 2 is " + d.evaluate("total * 2", 0));
    return ScriptDebugger.STEP_OVER;
});

ScriptEngine engine = ScriptEngine.javascript();
engine.setDebugger(debugger);
engine.eval("let price = 40;\nlet total = price * 1.2;\ntotal = Math.round(total);\ntotal");
```

When did you last see a phone app with a breakpoint in a macro?

## What would you do with it?

- **Pricing, commission and tax rules** that change more often than your app does.
- **Macros.** The twelve steps somebody repeats every Monday, in one button they made themselves.
- **Automations.** When an order is late and the customer is a VIP, notify Dana.
- **Mods.** Let players write the enemy's brain. They'll do things you'd never ship, and post videos of them.
- **AI that acts.** Let a model write five lines against an object you control, with a step limit, and look at them before they run.

The interpreters are plain Java, with no reflection and no native code, so a script gives the same result on iOS, Android, the desktop and the web.

They cover the language people use for this: functions, closures, exceptions, f-strings, comprehensions, arrow functions, template literals, and `math`, `json` and `random` in Python. There are no classes or generators, and nobody needs those in a discount rule. Use them for short scripts. A whole app written in Python is another story: {{< post-link path="/blog/and-now-for-something-completely-different" text="we compile that to native code" >}}.

The [scripting chapter](/developer-guide/scripting/) lists everything that's supported. And if you want to see a script run on an actual iPhone tonight, **[get the Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)** and push the sample above.

What would your customers write first? Tell me in the comments.

Tomorrow: {{< post-link path="/blog/one-link-for-every-platform" text="One Link for Every Platform" >}}.
