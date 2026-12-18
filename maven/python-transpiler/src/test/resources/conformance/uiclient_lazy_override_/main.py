# Java interop: a class reached only through a function-local import
# overrides a Java method that only Java calls (calcPreferredSize). Whole
# program dead-code removal must keep the override although no Python code
# names it. CPython cannot import java.*, so the .out file is written by
# hand -- do not regenerate it.


def make():
    from lzp.screen import Loud
    return Loud("x")


def calls():
    from lzp import screen
    return screen.calls


print(make().getPreferredSize().getWidth() > 0)
print(calls())
