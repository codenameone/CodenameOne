"""Runs a Codename One Python backend's ``java.`` imports under CPython.

A server built with Codename One imports Java the way an app does:
``from java.com.example.rules import Scoring`` names the class
``com.example.rules.Scoring`` on the build's class path, and the build
links it in. CPython has no such package, so a server that shares Java code
with its app -- a template's REST contract, its game rules -- could not run
its tests, or itself, under CPython.

``install(classpath)`` gives it one: it starts a JVM in this process
(JPype, ``pip install JPype1``) and adds an import hook that answers every
``java.<name>`` module with the JVM package ``<name>`` and every attribute
of it with the class of that name. ``java.java.lang`` is the package
``java.lang``, as in Codename One.

It is for CPython only, for tests and for running a server in development.
Nothing here is transpiled: keep it out of the application's ``src``.
"""
import importlib.abc
import importlib.machinery
import sys
import types

_PREFIX = "java"

# Why the JVM refused each class a ``java.`` attribute lookup named, by the
# module name Python would then try as a submodule. Without it a from-import
# of a class that failed to load fell back to importing ``java.<pkg>.<Class>``
# as a package, and the application held an empty package where the class
# was meant to be.
_failures = {}


class _JavaPackage(types.ModuleType):
    """``java.<name>``: the classes of the JVM package ``<name>`` as
    attributes, looked up when first named."""

    def __getattr__(self, name):
        if name.startswith("__"):
            raise AttributeError(name)
        import jpype
        jvm_name = self.__name__[len(_PREFIX) + 1:]
        qualified = (jvm_name + "." if jvm_name else "") + name
        try:
            cls = jpype.JClass(qualified)
        except Exception as e:
            # The JVM's own message names the real cause: a class that is
            # absent, or one whose static initializer or dependency failed.
            message = "no Java class %s on the class path: %s" % (qualified, e)
            _failures[self.__name__ + "." + name] = message
            raise AttributeError(message) from e
        if cls.class_.isInterface():
            cls = _implementable(cls)
        setattr(self, name, cls)
        return cls


def _implementable(iface):
    """A Java interface as a Python base class, the way Codename One offers
    it: ``class Keys(PdfSignatureProvider)`` is an implementation Java code
    can call. JPype cannot extend a Java type, so each subclass is turned
    into a JPype proxy class (``JImplements``) as it is defined; the
    interface's constants and static methods stay reachable through it."""
    import jpype
    defining = []

    class _Meta(type):
        def __new__(mcs, name, bases, ns):
            # A body that calls super() or names __class__ asks type() to
            # return the very class it defined, and JImplements returns a
            # class derived from it. There is nothing above it to reach.
            if "__classcell__" in ns and not defining and "_java_interface" not in ns:
                raise TypeError(name + " implements a Java interface and cannot use super() or __class__")
            cls = super().__new__(mcs, name, bases, ns)
            # JImplements derives a class of its own from this one; that
            # class, and the base below, are left as they are.
            if defining or "_java_interface" in ns:
                return cls
            for method in iface.class_.getMethods():
                member = getattr(cls, str(method.getName()), None)
                if callable(member):
                    setattr(cls, str(method.getName()), jpype.JOverride(member))
            defining.append(cls)
            try:
                return jpype.JImplements(iface)(cls)
            finally:
                defining.pop()

        def __getattr__(cls, name):
            return getattr(iface, name)

    class _Interface(metaclass=_Meta):
        _java_interface = iface

        # JPype asks a proxy for every abstract method, Object's included
        # (Comparator declares equals); a Python object answers them itself.
        def equals(self, other):
            return self is other

        def hashCode(self):
            return id(self) & 0x7fffffff

        def toString(self):
            return object.__repr__(self)

    _Interface.__name__ = str(iface.class_.getSimpleName())
    return _Interface


class _Loader(importlib.abc.Loader):
    def create_module(self, spec):
        module = _JavaPackage(spec.name)
        module.__path__ = []
        return module

    def exec_module(self, module):
        pass


class _Finder(importlib.abc.MetaPathFinder):
    def find_spec(self, fullname, path=None, target=None):
        if fullname != _PREFIX and not fullname.startswith(_PREFIX + "."):
            return None
        failure = _failures.get(fullname)
        if failure is not None:
            # A class that failed to load is not a package to import.
            raise ImportError(failure, name=fullname)
        return importlib.machinery.ModuleSpec(fullname, _Loader(), is_package=True)


def install(classpath):
    """Starts the JVM on ``classpath`` (a list of jars and directories) and
    routes ``java.`` imports to it. Calling it again does nothing."""
    import jpype
    if not jpype.isJVMStarted():
        jpype.startJVM(classpath=list(classpath), convertStrings=True)
    if not any(isinstance(f, _Finder) for f in sys.meta_path):
        for name in [n for n in sys.modules if n == _PREFIX or n.startswith(_PREFIX + ".")]:
            del sys.modules[name]
        sys.meta_path.insert(0, _Finder())


def maven_jar(repo, group, artifact, version):
    """The path of a jar in a Maven repository directory."""
    import os
    return os.path.join(repo, *group.split(".")) + "/%s/%s/%s-%s.jar" % (artifact, version, artifact, version)
