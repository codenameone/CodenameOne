# Gaps found while porting Parley to Python

## `Calendar.DAY_OF_YEAR` is not visible from Python

`Ports/CLDC11/src/java/util/Calendar.java` declares `static final int DAY_OF_YEAR = 6;`
without `public`, so the Python edition, which sees the device class library,
has no such attribute. The Java edition compiles against the JDK, where it is public.

Repro (any Python module):

    from java.java.util import Calendar
    print(Calendar.getInstance().get(Calendar.DAY_OF_YEAR))

Error: `AttributeError: 'java_class' object has no attribute 'DAY_OF_YEAR'`

`parley/ui/ui.py` `dayNumber` uses YEAR, MONTH and DAY_OF_MONTH instead, which
gives the same "same day or not" answer. Declaring the constant `public` in
CLDC11 would close the gap.

## `isinstance(x, Form)` is false for an instance of a Python subclass of Form

Repro:

    from java.com.codename1.ui import Form

    class Mine(Form):
        def __init__(self):
            Form.__init__(self)

    f = Mine()
    print(isinstance(f, Form))   # expected True

Observed: the check is false, so `ui.back(f, leave)` treated a `ChatForm`
(a Python `Form` subclass) as a function and failed with
`TypeError: 'ChatForm' object is not callable`. `parley/ui/ui.py` `back` tests
`callable(leave)` instead.
