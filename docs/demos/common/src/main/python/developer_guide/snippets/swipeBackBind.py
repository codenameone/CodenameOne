# Python twin of swipeBackBind.
from java.com.codename1.ui import Form
from java.com.codename1.ui.util import SwipeBackSupport


def snippet(currentForm: Form, destination: Form):
    # tag::swipeBackBind[]
    SwipeBackSupport.bindBack(currentForm, destination)
    # end::swipeBackBind[]
