# Python twin of unlayoutCallback.
from java.com.codename1.ui import Button, Form


def snippet(hi: Form, fall: Button):
    # tag::unlayoutCallback[]
    def afterUnlayout():
        hi.removeAll()
        hi.add(fall)
        hi.revalidate()

    hi.animateUnlayout(20000, 255, afterUnlayout)
    # end::unlayoutCallback[]
