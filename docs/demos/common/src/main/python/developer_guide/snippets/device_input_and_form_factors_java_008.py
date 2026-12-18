# Python twin of device-input-and-form-factors-java-008.
from java.com.codename1.ui import Form
from java.com.codename1.ui.layouts import FoldAvoidingLayout, GridLayout


# tag::device-input-and-form-factors-java-008[]
class GalleryForm(Form):
    def __init__(self):
        super().__init__("Gallery", FoldAvoidingLayout(GridLayout(3, 2)))

    def onFoldChanged(self, fold):
        # Runs before the form animates into the new layout
        self.setTitle("Gallery (unfolded)" if fold.isSeparating() else "Gallery")
# end::device-input-and-form-factors-java-008[]
