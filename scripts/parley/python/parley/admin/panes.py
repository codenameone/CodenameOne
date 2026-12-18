"""Where the admin console's screens go: one after another on a phone."""
from java.com.codename1.ui import Container
from java.com.codename1.ui.layouts import BorderLayout

from parley.ui import layouts, nav, ui


class Panes:
    """The phone arrangement of the console: every screen is a form of its own,
    and back pops the stack."""

    def __init__(self, previous):
        self._previous = previous
        self._screens = []

    def list(self, title, name, content, shown):
        form = ui.form(title, name)
        ui.back(form, self._previous)
        form.add(BorderLayout.CENTER, content)
        form.addShowListener(lambda e: shown())
        self._watch(form)
        del self._screens[:]
        self._screens.append(form)
        form.show()

    def page(self, title, name, content):
        self.list(title, name, content, lambda: None)

    def detail(self, title, name, content):
        while len(self._screens) > 1:
            self._screens.pop()
        self.over(title, name, content)

    def over(self, title, name, content):
        form = ui.form(title, name)
        ui.back(form, self.back)
        form.add(BorderLayout.CENTER, content)
        self._watch(form)
        self._screens.append(form)
        form.show()

    def _watch(self, form):
        layouts.dress(form)
        layouts.onChange(form, nav.home)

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
        return self._screens[len(self._screens) - 1]

    def picked(self, row):
        pass

    def reason(self, title, text, action, reason):
        self.over(title, "Reason", ui.reasonPage(text, action, reason))


def phone(previous):
    return Panes(previous)


def listed(filters, items):
    content = Container(BorderLayout())
    if filters is not None:
        content.add(BorderLayout.NORTH, filters)
    content.add(BorderLayout.CENTER, items)
    return content
