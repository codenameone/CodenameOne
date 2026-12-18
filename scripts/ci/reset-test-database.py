#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
"""Empty the samples' shared test database before the Python server tests.

The Java server tests run first on the same database and leave their rows
and tables behind. The Java server keeps sign-ins in its own security table
and the Python one in `account`, so a Python seed saw no account, inserted
the demo profile again and failed on the profile key. Dropping only the
Python tables is not enough either: a Java table's foreign key can hold one.

Usage: reset-test-database.py <the CN1_TEST_DATABASE_URL>
Needs SQLAlchemy and the driver (psycopg2 or PyMySQL) installed.
"""
import sys

from sqlalchemy import create_engine, text


def main(url):
    scheme, rest = url.split("://", 1)
    base, _, query = rest.partition("?")
    if scheme in ("postgres", "postgresql"):
        engine = create_engine("postgresql+psycopg2://" + rest)
        with engine.begin() as c:
            c.execute(text("DROP SCHEMA public CASCADE"))
            c.execute(text("CREATE SCHEMA public"))
    elif scheme in ("mysql", "mariadb"):
        name = base.rsplit("/", 1)[1]
        engine = create_engine("mysql+pymysql://" + base)
        with engine.begin() as c:
            c.execute(text("DROP DATABASE `%s`" % name))
            c.execute(text("CREATE DATABASE `%s`" % name))
    else:
        sys.exit("unsupported database URL scheme: " + scheme)
    print("Emptied the test database (" + scheme + ")")


if __name__ == "__main__":
    main(sys.argv[1])
