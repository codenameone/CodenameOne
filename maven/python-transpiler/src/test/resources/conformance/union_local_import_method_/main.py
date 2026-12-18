# A method called on a local bound, in two branches, to instances of classes
# from function-local `from pkg import module` imports: both classes'
# methods are live, and each call reaches its own class's.
import sys


def fits():
    return len(sys.argv) < 100


def build(flag):
    if flag and fits():
        from screens import split
        h = split.Split()
    else:
        from screens import single
        h = single.Single()
    h.start()
    return h.form()


print(build(True))
print(build(False))
