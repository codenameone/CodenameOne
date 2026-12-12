# Python twin of media-edit-imgly.
from java.com.codename1.ai import LlmClient
from java.com.codename1.ai.edit import EditSession, ImglyCoDesign
from java.com.codename1.ui import Image


def snippet():
    # tag::media-edit-imgly[]
    session = EditSession.forImage(Image.createImage(480, 320, 0xff3366cc))
    codesign = ImglyCoDesign("https://design.example.com/mcp", "YOUR_TOKEN")

    def on_ready(r):
        # Keep refining on the device, in the same session the local agent uses.
        codesign.importInto(session)

    codesign.edit(LlmClient.anthropic("YOUR_API_KEY"), "An Instagram post for our summer sale, export a PNG").ready(on_ready)
    # end::media-edit-imgly[]
