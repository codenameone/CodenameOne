"""pytest plugin: a test that hangs says where, and ends the run.

Lingo's tests take 12 seconds, and once held a CI job for five hours until
GitHub cancelled it, without a line of output to show what they waited for.
pytest's own answer, its faulthandler plugin, is switched off in the servers'
``pyproject.toml``: it handles SIGSEGV, which the JVM in the process uses
itself. The timer below is the part of ``faulthandler`` that installs no
signal handler. It prints the stack of every Python thread and exits with
status 1.

    PYTHONPATH=scripts/python-backend python -m pytest -p hang_dump ...

The clock starts again for every test, and covers the imports before the
first one. ``CN1_TEST_HANG_SECONDS`` changes it from ten minutes.
"""
import faulthandler
import os

import pytest

SECONDS = float(os.environ.get("CN1_TEST_HANG_SECONDS", "600"))
# "-p" loads this before pytest redirects descriptor 2 to capture output, and
# what a captured stream holds is lost when the process exits.
STDERR = os.dup(2)


def _arm():
    faulthandler.dump_traceback_later(SECONDS, exit=True, file=STDERR)


_arm()


@pytest.hookimpl(tryfirst=True)
def pytest_runtest_logstart(nodeid, location):
    _arm()


def pytest_unconfigure(config):
    faulthandler.cancel_dump_traceback_later()
