# Python twin of swipeBackBindExample.
from java.com.codename1.ui import Form
from java.com.codename1.ui.util import SwipeBackSupport


def snippet(dest: Form, hi: Form):
    # tag::swipeBackBindExample[]
    SwipeBackSupport.bindBack(dest, lambda args: hi)
    # end::swipeBackBindExample[]
