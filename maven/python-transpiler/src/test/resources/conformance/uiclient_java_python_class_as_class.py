# Java interop: a class written in Python passed where Java takes a Class.
# Form.getLayeredPane(Class, boolean) uses it as a key only, so each Python
# class has to be a Class of its own and the same one on every call; an
# imported Java class keeps working beside it. CPython cannot import java.*,
# so the .out file is written by hand -- do not regenerate it.
from java.com.codename1.ui import Container, Form, Label
from java.com.codename1.ui.layouts import BorderLayout


class ActivityPane:
    def __init__(self):
        self.rows = 0


class OtherPane:
    pass


form = Form("Keys", BorderLayout())
a = form.getLayeredPane(ActivityPane, True)
a.add(Label("one"))
again = form.getLayeredPane(ActivityPane, True)
other = form.getLayeredPane(OtherPane, False)
java = form.getLayeredPane(Label, True)
print(isinstance(a, Container), again.getComponentCount(), other.getComponentCount(), java.getComponentCount())
print(a is again, a is other, a is java, other is java)
# The class is still the Python class everywhere else.
p = ActivityPane()
print(type(p) is ActivityPane, p.rows, ActivityPane.__name__)
try:
    form.getLayeredPane(p, True)
except TypeError:
    print("instance is not a class")
