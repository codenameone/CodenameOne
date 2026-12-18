# Python twin of registerAnimated.
from java.com.codename1.ui import Form, Label


def snippet(myForm: Form, status: Label):
    # tag::registerAnimated[]
    myForm.registerAnimated(status)
    # end::registerAnimated[]
