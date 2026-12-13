# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""Ledge's server, in Python: the same routes, JSON and rules as the Java
server in ``backend``, so either one serves the app.

Each package mirrors the Java package of the same name -- ``account``,
``run``, ``progress``, ``shop``, ``friends``, ``admin``, ``push``, ``ai`` --
and each Java class is a module of the same name in snake case. Services are
module functions taking the request's SQLAlchemy ``Session`` first, where
the Java ones were Spring beans with repositories injected. The game rules
stay in Java, shared with the app: ``ledge.levels`` is the one door to them.
"""
