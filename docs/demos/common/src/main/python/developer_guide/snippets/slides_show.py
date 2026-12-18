# Python twin of slides-show (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.presentation import SlideShow
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def show(deck):
    # tag::slides-show[]
    form = Form("Deck", BorderLayout())
    show_ = SlideShow(deck)
    form.add(BorderLayout.CENTER, show_)
    # end::slides-show[]
    return form
