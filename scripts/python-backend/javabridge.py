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


class _JavaPackage(types.ModuleType):
    """``java.<name>``: the classes of the JVM package ``<name>`` as
    attributes, looked up when first named."""

    def __getattr__(self, name):
        if name.startswith("__"):
            raise AttributeError(name)
        import jpype
        jvm_name = self.__name__[len(_PREFIX) + 1:]
        try:
            cls = jpype.JClass((jvm_name + "." if jvm_name else "") + name)
        except Exception:
            raise AttributeError("no Java class %s.%s on the class path" % (jvm_name, name))
        setattr(self, name, cls)
        return cls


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
