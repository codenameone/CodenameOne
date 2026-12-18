# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# Licensed under the GNU General Public License version 2 with the Classpath
# exception, as the rest of the Codename One Python runtime.

"""Python classes that extend Java classes.

The transpiler rewrites ``class Dot(Component)`` to extend a class it
generates, ``_cn1_peerN(JavaPeer)``, where N numbers the Java base. An
instance then has a Java peer: an object of a Java subclass of the base, also
generated, whose overrides call the Python methods. Java code is handed the
peer, Python code its own object (see the runtime's PyPeer).

Attributes the Python class does not define are the peer's, so ``self.getX()``
reaches the Java method; ``super().paint(g)`` reaches the Java superclass's
through the generated class's ``paint``, which calls ``java_super``.
"""

from java.com.codename1.python.runtime import JavaBridge


class JavaPeer:
    _cn1_base = -1

    def __init__(self, *args):
        # None first: the bridge hands this object to the peer's constructor,
        # and until the peer exists the object stands for itself.
        self._cn1_peer = None
        self._cn1_peer = JavaBridge.newPeer(type(self)._cn1_base, self, list(args))

    def __getattr__(self, name):
        if name == "_cn1_peer":
            # A subclass whose __init__ never called super().__init__(): the
            # Java base's no-argument constructor, on first use.
            self._cn1_peer = None
            self._cn1_peer = JavaBridge.newPeer(type(self)._cn1_base, self, [])
            return self._cn1_peer
        return JavaBridge.peerAttr(self._cn1_peer, name)


def java_super(obj, name):
    """The Java superclass's method ``name`` of ``obj``'s peer."""
    return JavaBridge.superAttr(obj._cn1_peer, name)
