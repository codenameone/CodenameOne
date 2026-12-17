# Python twin of animationManagerFlush.
from java.com.codename1.ui import Button, Container


def snippet(cnt: Container, myButton: Button):
    # tag::animationManagerFlush[]
    cnt.add(myButton)
    componentCount: int = cnt.getComponentCount()
    cnt.animateLayout(300)

    def afterFlush():
        cnt.removeComponent(myButton)
        if componentCount == cnt.getComponentCount():
            # this shouldn't happen...
            pass

    cnt.getAnimationManager().flushAnimation(afterFlush)
    # end::animationManagerFlush[]
