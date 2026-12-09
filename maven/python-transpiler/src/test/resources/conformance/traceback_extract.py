import traceback


def leaf():
    raise ValueError("boom")


def middle():
    leaf()


def outer():
    middle()


class Worker:
    def run(self):
        raise KeyError("k")


def via_lambda():
    f = lambda: leaf()
    f()


def show(fn):
    try:
        fn()
    except Exception as e:
        tb = traceback.extract_tb(e.__traceback__)
        print([f.name for f in tb])
        print(tb[-1].name, tb[0].name, len(tb), len(tb[-1]))
        print(tb[-1].lineno, tb[-1][2], tb[-1][1] == tb[-1].lineno)
        print([f.lineno for f in tb[1:]])
        print(isinstance(tb[0].filename, str))


show(leaf)
show(outer)
show(Worker().run)
show(lambda: outer())
show(via_lambda)

try:
    outer()
except Exception as e:
    print(traceback.extract_tb(e.__traceback__)[-1].name)
    print(len(traceback.extract_tb(e.__traceback__, limit=1)))
    print(traceback.extract_tb(None))


class Maker:
    def __init__(self, bad):
        if bad:
            raise RuntimeError("init")

    def do_it(self):
        def inner():
            raise OSError("x")
        inner()


show(lambda: Maker(True))
show(Maker(False).do_it)
