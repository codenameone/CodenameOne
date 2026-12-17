# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# Licensed under the GNU General Public License version 2 with the Classpath
# exception, as the rest of the Codename One Python runtime.
"""Starlette's WSGIMiddleware (deprecated there in favour of a2wsgi)."""
from a2wsgi import WSGIMiddleware

__all__ = ["WSGIMiddleware"]
