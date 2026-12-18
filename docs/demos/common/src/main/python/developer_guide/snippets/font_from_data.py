# Python twin of font-from-data (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.io import Log, Storage
from java.com.codename1.ui import CN, Font, Label


def fontFromStorage():
    # tag::font-from-data[]
    label = Label("Handlee")
    base = None
    if Font.isTrueTypeStreamSupported():
        try:
            in_ = Storage.getInstance().createInputStream("Handlee-Regular.ttf")
            base = Font.createTrueTypeFontFromData("Handlee", in_)
        except IOError as err:
            Log.e(err)
    if base is None:
        base = Font.createTrueTypeFont("native:MainRegular")
    label.getAllStyles().setFont(base.derive(CN.convertToPixels(4), Font.STYLE_PLAIN))
    # end::font-from-data[]
    return label
