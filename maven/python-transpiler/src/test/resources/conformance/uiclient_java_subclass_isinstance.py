# Java interop: isinstance and issubclass see a Python subclass of a Java
# class as that class, its Java superclasses and every interface it
# implements. A Python subclass of Form was not an instance of Form, so a
# helper taking "a form or a function" treated the form as the function.
# CPython cannot import java.*, so the .out file is written by hand -- do
# not regenerate it.
from java.com.codename1.ui import Component, Container, Form, Label, TopLevelContainer
from java.com.codename1.ui.animations import Animation


class Mine(Form):
    def __init__(self):
        Form.__init__(self)


class Deeper(Mine):
    pass


def kind(x):
    if isinstance(x, Form):
        return "form"
    if callable(x):
        return "function"
    return "other"


f = Mine()
d = Deeper()
print(isinstance(f, Form), isinstance(f, Container), isinstance(f, Component))
print(isinstance(d, Form), isinstance(d, Mine), isinstance(d, Label))
print(isinstance(f, (Label, Form)), isinstance(f, TopLevelContainer), isinstance(d, Animation))
print(issubclass(Mine, Form), issubclass(Deeper, Container), issubclass(Mine, Label))
print(issubclass(Deeper, TopLevelContainer), issubclass(Mine, Animation), issubclass(Mine, Mine))
print(kind(f), kind(d), kind(lambda: 1), kind(3))
