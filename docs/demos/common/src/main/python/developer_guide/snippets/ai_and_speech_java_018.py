# Python twin of ai-and-speech-java-018 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ai import ChatMessage, ChatRequest, Tool, ToolChoice
from java.com.codename1.io import JSONParser, Log
from java.java.lang import Integer
from java.java.util import Collections, HashMap


def snippet(openai):
    # tag::ai-and-speech-java-018[]
    def getWeather(argumentsJson):
        args = JSONParser.parseJSON(argumentsJson)
        # Serialize rather than concatenate: the city is a value the
        # model produced, and a quote or backslash in it would emit
        # malformed JSON that cannot be sent back as a tool result.
        result = HashMap()
        result.put("tempC", Integer.valueOf(22))
        result.put("city", args.get("city"))
        return JSONParser.toJson(result)

    weather = Tool(
        "get_weather",
        "Return the current weather for a city.",
        ('{"type":"object","properties":{'
         '"city":{"type":"string"}},'
         '"required":["city"]}'),
        getWeather)

    req = (ChatRequest.builder()
           # No model named: the client's default applies, which the
           # simulator's Ollama redirect sets for you. Naming a cloud model
           # asks a local server for one it does not have.
           .addMessage(ChatMessage.user("What is the weather in Tel Aviv?"))
           .tools(Collections.singletonList(weather))
           .toolChoice(ToolChoice.AUTO)
           .build())

    def onReply(resp):
        if resp.getToolCalls().isEmpty():
            # ToolChoice.AUTO lets the model answer without reaching for a
            # tool, and that answer is this response. There is nothing to
            # send back.
            Log.p(resp.getText())
            return

        # Otherwise the response is the model asking for the tools, not the
        # answer. Run every call it asked for, then send the conversation
        # back once with a result for each: the assistant message names all
        # of them, and a follow-up carrying only some is rejected as an
        # incomplete tool-call sequence.
        followUp = (ChatRequest.builder()
                    .addMessage(ChatMessage.user("What is the weather in Tel Aviv?"))
                    .addMessage(resp.getAssistantMessage()))
        for call in resp.getToolCalls():
            try:
                result = call.execute(Collections.singletonList(weather))
                followUp.addMessage(ChatMessage.toolResult(call.getId(), result))
            except Exception as err:
                # execute() runs your own handler, so it can fail for any
                # reason, and this callback has nowhere to propagate to.
                # The turn still needs a result for this id.
                Log.e(err)
                followUp.addMessage(ChatMessage.toolResult(call.getId(),
                                                           '{"error": "the tool failed"}'))
        openai.chat(followUp.build()).ready(lambda answer: Log.p(answer.getText()))

    openai.chat(req).ready(onReply)
    # end::ai-and-speech-java-018[]
