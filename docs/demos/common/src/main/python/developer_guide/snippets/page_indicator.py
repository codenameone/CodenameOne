# Python twin of page-indicator.
from java.com.codename1.components import PageIndicator
from java.com.codename1.ui import Form, Label, Tabs
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::page-indicator[]
    form = Form("Pages", BorderLayout())
    pages = Tabs()
    pages.hideTabs()
    pages.addTab("", Label("First page"))
    pages.addTab("", Label("Second page"))
    pages.addTab("", Label("Third page"))
    dots = PageIndicator()
    dots.bind(pages)
    form.add(BorderLayout.CENTER, pages).add(BorderLayout.SOUTH, dots)
    form.show()
    # end::page-indicator[]
