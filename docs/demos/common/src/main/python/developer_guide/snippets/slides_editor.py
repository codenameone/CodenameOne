# Python twin of slides-editor (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.presentation import PresentationModel, SlideView
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import BorderLayout


def editor(deck):
    # tag::slides-editor[]
    model = PresentationModel(deck)
    editor_ = SlideView(model)
    form = Form("Editor", BorderLayout())
    form.add(BorderLayout.CENTER, editor_)
    editor_.setSelection("a3")
    # end::slides-editor[]
    return form
