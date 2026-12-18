# Python twin of provider.
from java.com.codename1.continuity import Continuity, StateProvider
from java.com.codename1.ui import Form, TextField
from java.java.util import HashMap


# tag::provider[]
class _DraftState(StateProvider):
    def __init__(self, form):
        super().__init__()
        self.form = form

    def saveState(self):
        state = HashMap()
        state.put("draft", self.form.draftField.getText())
        return state

    def restoreState(self, state):
        self.form.draftField.setText(state.get("draft"))


class DraftForm(Form):
    def __init__(self):
        super().__init__()
        self.draftField = TextField()

    def init(self, context):
        Continuity.setStateProvider(_DraftState(self))
# end::provider[]
