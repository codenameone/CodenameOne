# Python twin of the-components-of-codename-one-java-148.
from java.com.codename1.ui import TextField


def snippet():
    # tag::the-components-of-codename-one-java-148[]
    def automoveToNext(current, next):
        def onDataChanged(type, index):
            val = current.getText()
            # more than one digit can arrive at once from a paste or autofill, so
            # keep four and hand the whole remainder on -- the next field's own
            # listener splits it again if it is still too long
            if len(val) > 4:
                current.stopEditing()
                current.setText(val[:4])
                rest = val[4:]
                next.setText(rest)
                if len(rest) <= 4:
                    # a longer remainder means the next field's listener is still
                    # splitting; let the last one in the chain take the focus
                    next.startEditingAsync()

        current.addDataChangedListener(onDataChanged)
    # end::the-components-of-codename-one-java-148[]
