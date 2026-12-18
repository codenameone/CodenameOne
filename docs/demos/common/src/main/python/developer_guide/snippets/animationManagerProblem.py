# Python twin of animationManagerProblem.
from java.com.codename1.ui import Button, Container


def snippet(cnt: Container, myButton: Button):
    # tag::animationManagerProblem[]
    cnt.add(myButton)
    componentCount: int = cnt.getComponentCount()
    cnt.animateLayout(300)
    cnt.removeComponent(myButton)
    if componentCount == cnt.getComponentCount():
        # this will happen...
        pass
    # end::animationManagerProblem[]
