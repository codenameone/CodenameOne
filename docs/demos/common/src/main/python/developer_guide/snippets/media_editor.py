# Python twin of media-editor.
from java.com.codename1.ai import LlmClient
from java.com.codename1.ai.edit import EditAgent, EditSession, MediaEditor
from java.com.codename1.ui import Form, Image
from java.com.codename1.ui.layouts import BorderLayout


def snippet():
    # tag::media-editor[]
    photo = Image.createImage(480, 320, 0xff3366cc)
    session = EditSession.forImage(photo)
    editor = MediaEditor(session)
    editor.setAgent(EditAgent.create(LlmClient.system()))

    form = Form("Edit", BorderLayout())
    form.add(BorderLayout.CENTER, editor)
    form.show()
    # end::media-editor[]
