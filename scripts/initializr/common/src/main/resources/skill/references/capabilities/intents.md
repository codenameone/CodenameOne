# com.codename1.intents

Public API in `com.codename1.intents` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AppEntity |  | com.codename1.intents.AppEntity | The platform-facing view of one of your app's nouns -- an order, a playlist, a saved route. | 
com.codename1.intents |  | com.codename1.intents | App intents: the capabilities your application offers to the world outside it. | 
com.codename1.intents.spi |  | com.codename1.intents.spi | The platform seam of the app intents framework. | 
DynamicIntent |  | com.codename1.intents.DynamicIntent | A named parameterization of an intent your application already declares -- "reorder my usual", "call Mum" -- built from data only known at runtime. | 
EntitySelectionHandler |  | com.codename1.intents.EntitySelectionHandler | Receives the tap on a piece of content this application published to device search with Intents#index. | 
Exposure |  | com.codename1.intents.Exposure | Which consumers an intent is offered to. | 
IntentBridge |  | com.codename1.intents.spi.IntentBridge | The platform seam of the app intents framework, implemented by ports and returned from CodenameOneImplementation.getIntentBridge() -- null on unsupported ports, which makes the whole public API an inert no-op. | 
IntentCompletion |  | com.codename1.intents.IntentCompletion | Receives the outcome of an invocation started through Intents#dispatchInvocation. | 
IntentContext |  | com.codename1.intents.IntentContext | The circumstances one invocation runs under. | 
IntentDates |  | com.codename1.intents.IntentDates | The one definition of what counts as a moment in time. | 
IntentDeclaration |  | com.codename1.intents.IntentDeclaration | Everything the framework knows about one declared intent. | 
IntentDispatcher |  | com.codename1.intents.IntentDispatcher | Internal contract between the build-time-generated intent table and the framework. | 
IntentParameterInfo |  | com.codename1.intents.IntentParameterInfo | One parameter of a declared intent, as the framework and the simulator see it. | 
IntentParameterType |  | com.codename1.intents.IntentParameterType | The parameter kinds an intent can accept. | 
IntentResult |  | com.codename1.intents.IntentResult | What an intent handler hands back. | 
Intents | Siri shortcuts, App Intents, App Actions, voice assistant actions | com.codename1.intents.Intents | The entry point for app intents: the capabilities your application offers to the outside world. | 
IntentSerializer |  | com.codename1.intents.IntentSerializer | Serializes intent declarations, entities and results to the wire format the platform bridges consume: a compact JSON document plus PNG blobs named by content hash. | 
IntentSource |  | com.codename1.intents.IntentSource | Where an intent invocation came from. | 
