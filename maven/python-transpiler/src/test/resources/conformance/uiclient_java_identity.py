# Java interop: `is` compares Java objects by identity, however each side
# was reached. A Java object crosses into Python wrapped, and the same Form
# handed back twice was two wrappers, so `l.getComponentForm() is f` -- the
# shape of an app's "is this form still showing" check -- was never true.
# CPython cannot import java.*, so the .out file is written by hand -- do
# not regenerate it.
from java.com.codename1.ui import Container, Form, Label

f = Form("Home")
c = Container()
l = Label("x")
c.add(l)
f.add(c)
print(l.getComponentForm() is f, l.getComponentForm() is not f)
print(c.getComponentAt(0) is l, l.getParent() is c, l.getParent() is f)
g = Form("Other")
print(l.getComponentForm() is g, l.getComponentForm() is not g)
same = [x for x in [f, g] if x is l.getComponentForm()]
print(len(same), same[0].getTitle())
