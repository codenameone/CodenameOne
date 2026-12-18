# Python twin of animationManagerWait.
from java.com.codename1.ui import Button, Container


def snippet(cnt: Container, myButton: Button):
    # tag::animationManagerWait[]
    cnt.add(myButton)
    componentCount: int = cnt.getComponentCount()
    cnt.animateLayoutAndWait(300)
    cnt.removeComponent(myButton)
    if componentCount == cnt.getComponentCount():
        # this probably won't happen...
        pass
    # end::animationManagerWait[]
