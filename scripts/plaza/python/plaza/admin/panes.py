"""Where an admin screen's pieces go. A phone puts each on a screen of its own;
the console on a wide window puts the list in the middle and the detail beside
it. The screens that fill them are written once, against this."""
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BorderLayout

from plaza.ui import layouts, nav, ui


class Panes:
    """What a screen is shown in. A subclass places the pieces."""

    def list(self, title, name, content, shown):
        raise NotImplementedError

    def page(self, title, name, content):
        raise NotImplementedError

    def detail(self, title, name, content):
        raise NotImplementedError

    def over(self, title, name, content):
        raise NotImplementedError

    def back(self):
        raise NotImplementedError

    def home(self):
        raise NotImplementedError

    def refresh(self):
        raise NotImplementedError

    def form(self):
        raise NotImplementedError

    def picked(self, row):
        """A row was chosen: the console marks it."""

    def reason(self, title, text, action, reason):
        """Asks why, then calls ``reason(why)``."""
        self.over(title, "Reason", ui.reasonPage(text, action, reason))


class _Phone(Panes):
    def __init__(self, previous):
        super().__init__()
        self._previous = previous
        self._screens = []

    def list(self, title, name, content, shown):
        f = ui.form(title, name)
        ui.back(f, self._previous)
        f.add(BorderLayout.CENTER, content)
        f.addShowListener(lambda e: shown())
        self._watch(f)
        del self._screens[:]
        self._screens.append(f)
        f.show()

    def page(self, title, name, content):
        self.list(title, name, content, lambda: None)

    def detail(self, title, name, content):
        while len(self._screens) > 1:
            self._screens.pop()
        self.over(title, name, content)

    def over(self, title, name, content):
        f = ui.form(title, name)
        ui.back(f, self.back)
        f.add(BorderLayout.CENTER, content)
        self._watch(f)
        self._screens.append(f)
        f.show()

    def _watch(self, f):
        layouts.dress(f)
        layouts.onChange(f, nav.home)

    def back(self):
        if len(self._screens) > 1:
            self._screens.pop()
        self.form().showBack()

    def home(self):
        while len(self._screens) > 1:
            self._screens.pop()
        self.form().showBack()

    def refresh(self):
        layouts.dress(self.form())
        ui.refresh(self.form())

    def form(self):
        return self._screens[-1]


def phone(previous):
    return _Phone(previous)


def listed(filters, lst):
    """A list under an optional strip of filters."""
    content = Container(BorderLayout())
    if filters is not None:
        content.add(BorderLayout.NORTH, filters)
    content.add(BorderLayout.CENTER, lst)
    return content
