# Python on the device runtime: a package, a standard library module, a
# generator, an exception, and a form whose button is a Python function.
import json

from java.com.codename1.ui import Form, Button, Label
from java.com.codename1.ui.layouts import BoxLayout
from shapes import Square, Circle


def evens(limit):
    n = 0
    while n < limit:
        yield n
        n += 2


def caught():
    try:
        {}["missing"]
    except KeyError as e:
        return "KeyError " + repr(e.args[0])
    return "nothing raised"


areas = [s.area() for s in (Square(3), Circle(1))]
doc = json.dumps({"areas": areas, "evens": list(evens(7))}, sort_keys=True)
print("PROBE python:", doc, caught())

form = Form("Python probe", BoxLayout.y())
count = Label("Tapped 0 times")
taps = [0]


def on_tap(event):
    taps[0] += 1
    count.setText("Tapped " + str(taps[0]) + " times")
    form.revalidate()


tap = Button("Tap me")
tap.addActionListener(on_tap)
form.add(Label(doc)).add(tap).add(count)
form.show()
