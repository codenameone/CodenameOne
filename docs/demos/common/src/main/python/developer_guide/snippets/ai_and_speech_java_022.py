# Python twin of ai-and-speech-java-022 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import GenerateImageRequest, ImageGenerator
from java.com.codename1.ui import Display, Label


def snippet(sessionToken):
    # tag::ai-and-speech-java-022[]
    # Through your own endpoint, as the credentials section requires:
    # ImageGenerator.openai(apiKey) would put the billable provider key on
    # the device. ImageGenerator.onDevice() is the other option, and needs
    # the cn1-ai-stablediffusion cn1lib.
    gen = ImageGenerator.openAiCompatible(
        "https://api.example.com/ai/v1", sessionToken)
    req = GenerateImageRequest(
        "A pastel watercolor of a Tel Aviv beach at sunset")
    req.setSize("1024x1024")
    req.setQuality("hd")

    def onImage(image):
        preview = Label(image)
        Display.getInstance().getCurrent().add(preview).revalidate()

    gen.generate(req).ready(onImage)
    # end::ai-and-speech-java-022[]
