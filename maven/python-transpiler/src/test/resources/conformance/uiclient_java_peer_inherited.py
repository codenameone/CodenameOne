# Java interop: a Java method one Python subclass overrides (calcPreferredSize)
# is overridden in every generated peer of that base, so Java calls it on a
# subclass that does not define it too, and the call has to reach the Java
# method through the generated base. CPython cannot import java.*, so the
# .out file is written by hand -- do not regenerate it.
from java.com.codename1.ui import Form, Label
from java.com.codename1.ui.layouts import BorderLayout

calls = []


class Loud(Label):
    def calcPreferredSize(self):
        calls.append("loud")
        return super().calcPreferredSize()


class Plain(Form):
    def __init__(self):
        super().__init__("plain", BorderLayout())


f = Plain()
f.add(BorderLayout.CENTER, Loud("x"))
print(f.getPreferredSize().getWidth() > 0)
print(Loud("y").getPreferredSize().getWidth() > 0)
print(calls)
print(f.getTitle())
