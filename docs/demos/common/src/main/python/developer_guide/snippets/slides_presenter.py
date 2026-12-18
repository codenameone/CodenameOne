# Python twin of slides-presenter (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.presentation import SlideShow
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def presenter(deck):
    # tag::slides-presenter[]
    form = Form("Presenter", BorderLayout())
    show = SlideShow(deck)
    show.setPresenterMode(True)
    form.add(BorderLayout.CENTER, show)
    # end::slides-presenter[]
    return form
