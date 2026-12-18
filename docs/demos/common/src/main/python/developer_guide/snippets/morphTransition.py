# Python twin of morphTransition.
from java.com.codename1.ui import Component, Container, Form, Image, Label
from java.com.codename1.ui.animations import MorphTransition
from java.com.codename1.ui.layouts import BorderLayout


class MockDemo:
    # The demo the chapter shows: a display name and an icon.
    def getDisplayName(self) -> str:
        return "Demo"

    def getDemoIcon(self) -> Image:
        return None


def wrapInShelves(n: int) -> Container:
    return Container()


def snippet(currentDemo: MockDemo, n: int, backCommand, f: Form):
    # tag::morphTransition[]
    demoForm = Form(currentDemo.getDisplayName())
    demoForm.setScrollable(False)
    demoForm.setLayout(BorderLayout())
    demoLabel = Label(currentDemo.getDisplayName())
    demoLabel.setIcon(currentDemo.getDemoIcon())
    demoLabel.setName("DemoLabel")
    demoForm.addComponent(BorderLayout.NORTH, demoLabel)
    demoForm.addComponent(BorderLayout.CENTER, wrapInShelves(n))
    # ...
    demoForm.setBackCommand(backCommand)
    demoForm.setTransitionOutAnimator(
        MorphTransition.create(3000).morph(
            currentDemo.getDisplayName(),
            "DemoLabel"))
    f.setTransitionOutAnimator(
        MorphTransition.create(3000).morph(
            currentDemo.getDisplayName(),
            "DemoLabel"))
    demoForm.show()
    # end::morphTransition[]
