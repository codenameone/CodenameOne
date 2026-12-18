# Python twin of ai-and-speech-on-device-inference (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai.inference import InferenceOptions, InferenceSession, ModelSource, Tensor
from java.com.codename1.io import Log


def snippet(pixels, consume):
    # tag::ai-and-speech-on-device-inference[]
    def onSession(session):
        input = Tensor.floats("serving_default_input",
                              [1, 224, 224, 3], pixels)

        def onOutputs(outputs):
            try:
                consume(outputs[0])
            finally:
                session.close()

        def onRunError(error):
            try:
                Log.e(error)
            finally:
                session.close()

        session.run([input]).ready(onOutputs).except_(onRunError)

    (InferenceSession.open(
        ModelSource.resource("/models/classifier.tflite"),
        InferenceOptions().accelerator(InferenceOptions.Accelerator.AUTO))
        .ready(onSession).except_(lambda error: Log.e(error)))
    # end::ai-and-speech-on-device-inference[]
