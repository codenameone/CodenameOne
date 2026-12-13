# A closure kept in a field and called through it enters its typed body by a
# class test on the function's body: several closures sharing the field, a
# subclass overriding the method that calls it, and the field given another
# closure later. A field that also holds plain functions, callables and
# lambdas goes the generic way.


class Packet:
    def __init__(self, link, n):
        self.link = link
        self.n = n


class Task:
    def __init__(self, fn, data):
        self.fn = fn
        self.data = data

    def run(self, p):
        return self.fn(p, self.data)


class LoudTask(Task):
    def run(self, p):
        r = super().run(p)
        return Packet(r, r.n * 10)


class Job:
    def __init__(self, fn, data):
        self.call = fn
        self.arg = data

    def go(self, p):
        return self.call(p, self.arg)


def plain(p, data):
    return Packet(None, 1000 if p is None else p.n - data.n)


class Callable:
    def __call__(self, p, data):
        return Packet(p, 7 if p is None else p.n + 7)


class Owner:
    def __init__(self, k):
        self.k = k

    def make(self):
        def fn(p, data):
            if p is None:
                return data
            return Packet(p, p.n + data.n + self.k)
        return fn

    def make_other(self):
        def fn(p, data):
            if p is None:
                return Packet(None, -1)
            return Packet(p.link, p.n * data.n)
        return fn

    def start(self):
        p = Packet(None, 5)
        q = Packet(p, 9)
        tasks = [Task(self.make(), Packet(None, 2)), Task(self.make_other(), Packet(None, 4)),
                 LoudTask(self.make(), Packet(None, 1))]
        total = 0
        for i in range(50):
            for t in tasks:
                total += t.run(p if i % 2 else None).n
                total += t.run(q).n
        print("closures", total)
        t = tasks[0]
        t.fn = Owner(100).make()
        print("again", t.run(q).n, t.run(None).n, t.run(q).link is q)
        mixed = [Job(plain, Packet(None, 3)), Job(Callable(), Packet(None, 0)),
                 Job(lambda a, b: Packet(a, 11 if a is None else a.n), Packet(None, 0))]
        for j in mixed:
            print(j.go(None).n, j.go(q).n)


Owner(3).start()
