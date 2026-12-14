# Transpiler and runtime gaps met by the Plaza port

`maven/python-transpiler` and `maven/python-runtime` were not changed. Each gap
has a minimal repro and the exact error.

## A Python class cannot extend two Java interfaces

The Java `Burst` is a `Painter` and an `Animation` at once (it is the glass
pane and it is the thing registered with the form's animation loop). The
transpiler makes one Java peer per Java base, and the object the form receives
is the peer of one of them.

```python
from java.com.codename1.ui import Painter
from java.com.codename1.ui.animations import Animation


class Both(Painter, Animation):
    def animate(self):
        return False

    def paint(self, g, rect=None):
        pass


form.setGlassPane(Both())        # accepted
form.registerAnimated(Both())    # fails
```

```
TypeError: com.codename1.generated.python.JavaInterop$Peer2.registerAnimated() got (Burst); it takes registerAnimated(Animation)
```

`plaza/ui/burst.py` keeps the behaviour by giving the clock its own small
`Animation` object (`_Tick`) next to the `Painter`. Once a class can extend both
interfaces, `_Tick` folds back into `Burst`.

## A bound Java method is not accepted where a Java `Runnable` is expected

```python
from java.com.codename1.ui.util import UITimer
UITimer.timer(520, False, form, graph.fitToView)   # graph is a Java object
```

```
TypeError: UITimer.timer() got (int, bool, com.codename1.ui.Form, java_method); it takes timer(int, boolean, Form, Runnable) or ...
```

A Python function or bound Python method is accepted, so the call site wraps it
in a lambda (`lambda: graph.fitToView()`).

## A parameter is typed from the Python subclass of one caller

`ui._Column` is a Python subclass of the Java `Container`. A method whose
parameter is reached by a `_Column` from one caller and a plain `Container`
from another is compiled as if it only ever held a `_Column`:

```python
class _Column(Container):
    pass

class F:
    def __init__(self):
        self._editor = _Column()

    def text(self, to=None):
        to = self._editor if to is None else to
        to.add(Label("x"))

    def go(self):
        self.text()                      # a _Column
        self.text(Container(BoxLayout.y()))   # a Container
```

```
TypeError: a value of type 'java_object' reached compiled code through a computed attribute name, where every named use holds another type
    at ...networkform.u_py_plaza$2eui$2eui_L2__Column(networkform.py:302)
```

Annotating the parameter did not help. `plaza/admin/networkform.py` passes the
choice through a module function annotated `-> Container` (`_target`), which
is the one place the port reshapes code around this.
