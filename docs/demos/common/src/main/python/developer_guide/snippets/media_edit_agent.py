# Python twin of media-edit-agent.
from java.com.codename1.ai import LlmClient
from java.com.codename1.ai.edit import EditAgent, EditSession
from java.com.codename1.io import Log
from java.com.codename1.ui import Image


def snippet():
    # tag::media-edit-agent[]
    session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc))
    # A cloud model gets the operations as tools. An on-device model
    # (LlmClient.system() or LlmClient.local(...)) gets the same operations
    # as a one-command-per-line script, picked automatically.
    agent = EditAgent.create(LlmClient.anthropic("YOUR_API_KEY"))

    def on_ready(r):
        Log.p(r.getText())  # the model's summary
        Log.p(str(r.getApplied()))  # the operations that ran
        Log.p(str(r.getErrors()))  # the ones that failed

    agent.edit(session, "Crop to a square, make it moodier and add the caption 'Friday'").ready(on_ready)
    # Everything the agent did is one undo step: session.getModel().undo()
    # end::media-edit-agent[]
