"""The Forge's form fields: a label beside an input, steppers for numbers,
pickers, checks and help text. Every field hands its value to a callable as
it changes."""
from java.com.codename1.components import SpanLabel
from java.com.codename1.ui import Button, CN, CheckBox, Container, Display, FontImage, Label, TextArea, TextField
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout
from java.com.codename1.ui.spinner import Picker

_LABEL_MM = 23.0


def row(label, input):
    c = Container(BorderLayout())
    c.setUIID("ForgeRow")
    l = Label(label, "ForgeLabel")
    l.setPreferredW(max(l.getPreferredW(), CN.convertToPixels(_LABEL_MM)))
    c.add(BorderLayout.WEST, l).add(BorderLayout.CENTER, input)
    return c


def text(label, name, value, max_, sink):
    t = TextField(value or "", label, 20, TextArea.ANY)
    t.setName(name)
    t.setMaxSize(max_)
    t.setUIID("ForgeField")
    t.addDataChangedListener(lambda type, index: sink(t.getText()))
    return row(label, t)


def area(label, name, value, max_, sink):
    t = TextArea(value or "", 3, 20)
    t.setName(name)
    t.setMaxSize(max_)
    t.setGrowByContent(True)
    t.setUIID("ForgeField")
    t.addDataChangedListener(lambda type, index: sink(t.getText()))
    c = BoxLayout.encloseY(Label(label, "ForgeLabel"), t)
    c.setUIID("ForgeRow")
    return c


def _show(v, scale, unit):
    n = str(v // 10) + "." + str(v % 10) if scale == 10 else str(v)
    return n + " " + unit if unit else n


def stepper(label, name, value, min_, max_, step, unit, sink, scale=1):
    """- and + buttons either side of a value kept between ``min_`` and
    ``max_``; with ``scale`` 10 the value is shown in tenths."""
    v = [max(min_, min(max_, value))]
    shown = Label(_show(v[0], scale, unit), "ForgeValue")
    shown.setName(name)
    hi = _show(max_, scale, unit)
    lo = _show(min_, scale, unit)
    shown.setText(hi if len(hi) >= len(lo) else lo)
    shown.setPreferredW(max(shown.getPreferredW(), CN.convertToPixels(19)))
    shown.setText(_show(v[0], scale, unit))
    less = Button("-", "ForgeStep")
    more = Button("+", "ForgeStep")
    less.setName(name + "-less")
    more.setName(name + "-more")

    def move(by):
        def go(e):
            v[0] = max(min_, min(max_, v[0] + by))
            shown.setText(_show(v[0], scale, unit))
            shown.getParent().revalidate()
            sink(v[0])
        return go

    less.addActionListener(move(-step))
    more.addActionListener(move(step))
    return row(label, BorderLayout.centerEastWest(shown, more, less))


def tenths(label, name, value, min_, max_, step, unit, sink):
    return stepper(label, name, value, min_, max_, step, unit, sink, 10)


def choice(label, name, options, selected, sink):
    p = Picker()
    p.setType(Display.PICKER_TYPE_STRINGS)
    p.setStrings(list(options))
    p.setSelectedString(options[max(0, min(len(options) - 1, selected))])
    p.setName(name)
    p.setUIID("ForgeChoice")
    arrow = Label("", "ForgeChoiceArrow")
    arrow.setMaterialIcon(FontImage.MATERIAL_ARROW_DROP_DOWN, 3.6)
    field = BorderLayout.center(p).add(BorderLayout.EAST, arrow)
    field.setUIID("ForgeField")
    field.setLeadComponent(p)

    def picked(e):
        s = p.getSelectedString()
        for i, o in enumerate(options):
            if o == s:
                sink(i)
                return

    p.addActionListener(picked)
    return row(label, field)


def check(label, name, value, sink):
    c = CheckBox(label)
    c.setUIID("ForgeCheck")
    c.setName(name)
    c.setSelected(value)
    c.addActionListener(lambda e: sink(c.isSelected()))
    return c


def help(text):
    l = SpanLabel(text)
    l.setTextUIID("ForgeHelp")
    return l


def indexOf(options, value):
    return options.index(value) if value in options else 0


def slug(name, fallback):
    """A lower case id made of the letters and digits of ``name``."""
    out = []
    for ch in name:
        if len(out) >= 30:
            break
        if "A" <= ch <= "Z":
            ch = ch.lower()
        if "a" <= ch <= "z" or "0" <= ch <= "9":
            out.append(ch)
        elif out and out[-1] != "-":
            out.append("-")
    s = "".join(out).rstrip("-")
    return fallback if len(s) < 2 else s
