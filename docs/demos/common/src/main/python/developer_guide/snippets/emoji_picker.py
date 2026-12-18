# Python twin of emoji-picker.
from java.com.codename1.components import EmojiPicker
from java.com.codename1.ui import Form, TextField
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::emoji-picker[]
    form = Form("Message", BorderLayout())
    message = TextField()
    emoji = EmojiPicker()
    emoji.bindTo(message)
    form.add(BorderLayout.NORTH, message)
    form.add(BorderLayout.CENTER, emoji)
    form.show()
    # end::emoji-picker[]
