"""A screen pushed on top of a home screen, which on a wide window shows the
home screen's menu docked down its side.

The menu is docked as the screen is shown, once the screen has its content:
what was in the content pane moves into a body beside the menu, with the place
each piece had. Everything the screen adds or takes away after that goes to the
body, so a screen is written the same way for a phone and a desktop and never
knows the menu is there."""
from java.com.codename1.ui import Container, Form
from java.com.codename1.ui.layouts import BorderLayout

from slate.ui import menu


class Screen(Form):

    def __init__(self, title):
        super().__init__(title, BorderLayout())
        self._body = None

    def show(self):
        menu.dock(self)
        super().show()

    def showBack(self):
        menu.dock(self)
        super().showBack()

    def dockBeside(self, side):
        """Moves the content beside ``side``. Called once, by the menu."""
        content = self.getContentPane()
        moved = Container(BorderLayout())
        while content.getComponentCount() > 0:
            child = content.getComponentAt(0)
            where = content.getLayout().getComponentConstraint(child)
            content.removeComponent(child)
            if where is None:
                moved.add(child)
            else:
                moved.add(where, child)
        content.add(BorderLayout.WEST, side)
        content.add(BorderLayout.CENTER, moved)
        self._body = moved

    def body(self):
        """Where the screen's own content is: the body beside the menu once
        docked, the content pane before."""
        return self.getContentPane() if self._body is None else self._body

    def addComponent(self, *args):
        if self._body is None:
            super().addComponent(*args)
        else:
            self._body.addComponent(*args)

    def removeComponent(self, cmp):
        if self._body is not None and cmp.getParent() is self._body:
            self._body.removeComponent(cmp)
        else:
            super().removeComponent(cmp)

    def removeAll(self):
        if self._body is None:
            super().removeAll()
        else:
            self._body.removeAll()
