# com.codename1.ai

Public API in `com.codename1.ai` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Barcode |  | com.codename1.ai.vision.Barcode | Portable barcode observation with normalized geometry. | 
BarcodeFormat |  | com.codename1.ai.vision.BarcodeFormat | The normalized symbology names Barcode#getFormat() reports, as constants instead of literals. | 
BarcodeScanner | on-device barcode detection, ML Kit barcode scanning | com.codename1.ai.vision.BarcodeScanner | Decodes barcodes and QR codes out of a still image or a camera frame. | references/ai-and-speech.md
ChatMessage |  | com.codename1.ai.ChatMessage | A single turn in a chat conversation. | 
ChatMessageEntry |  | com.codename1.ai.ChatMessageEntry | A ChatMessage shown as a conversation entry, so ChatView lays an AI turn out like any other message: user turns as outgoing, assistant turns as incoming, system and tool turns as system notices. | 
ChatRequest |  | com.codename1.ai.ChatRequest | The full request to LlmClient#chat(ChatRequest) / LlmClient#chatStream(ChatRequest, StreamingListener). | 
ChatResponse |  | com.codename1.ai.ChatResponse | The terminal response from a chat call. | 
Chunk |  | com.codename1.ai.rag.Chunk | A passage of a knowledge-base document, the unit retrieval returns. | 
Chunker |  | com.codename1.ai.rag.Chunker | Cuts a document into passages of about maxChars, on paragraph and then sentence boundaries, so that a retrieved passage reads as whole sentences. | 
CodeScanner | barcode scanner, QR scanner, scan QR code, zxing, ML Kit barcode, AVMetadataObject, mobile_scanner, DataScannerViewController | com.codename1.ai.vision.CodeScanner | A ready-made full-screen barcode and QR scanner. | references/ai-and-speech.md
CodeScannerOptions |  | com.codename1.ai.vision.CodeScannerOptions | Configuration for CodeScanner#scan(CodeScannerOptions). | 
com.codename1.ai |  | com.codename1.ai | Codename One's AI / LLM client surface plus the value types, streaming primitives, and chat-binding helpers that sit on top of it. | 
com.codename1.ai.edit |  | com.codename1.ai.edit | Agentic photo, design and video editing over com.codename1.art documents. | 
com.codename1.ai.guard |  | com.codename1.ai.guard | Prompt-injection defences for server code that calls a language model. | 
com.codename1.ai.inference |  | com.codename1.ai.inference | Reusable on-device inference sessions for .tflite models. | 
com.codename1.ai.language |  | com.codename1.ai.language | Vendor-neutral on-device language identification, translation, and smart reply. | 
com.codename1.ai.rag |  | com.codename1.ai.rag | Retrieval-augmented generation, for applications and the backend alike. | 
com.codename1.ai.vision |  | com.codename1.ai.vision | Vendor-neutral on-device vision APIs for still images and live camera frames: barcodes and QR codes, OCR, faces, image labels, body pose, person segmentation, and document correction. | 
ConversationStore |  | com.codename1.ai.ConversationStore | JSON-backed persistent conversation history. | 
DocumentScanner | document scanner, crop document photo, VisionKit scanner | com.codename1.ai.vision.DocumentScanner | Finds a page in a photo and returns it flattened, with the perspective corrected. | references/ai-and-speech.md
DocumentScanResult |  | com.codename1.ai.vision.DocumentScanResult | Corrected document pages returned as encoded image data. | 
EditAgent |  | com.codename1.ai.edit.EditAgent | Edits photos, designs and videos from plain language. | 
EditArguments |  | com.codename1.ai.edit.EditArguments | The arguments of one operation, whether they came from a tool call's JSON or from a line of an edit script. | 
EditOperation |  | com.codename1.ai.edit.EditOperation | One thing an agent, a script or the application can do to an EditSession: crop, adjust, add text and so on. | 
EditOperations |  | com.codename1.ai.edit.EditOperations | The standard operations of an EditSession: the canvas (crop, rotate, resize), layers (move, scale, rotate, flip, opacity, order, delete, duplicate), color (adjust, filter, any art.effects effect), text and shapes, AI... | 
EditResult |  | com.codename1.ai.edit.EditResult | What an agent turn or a script run did. | 
EditScript |  | com.codename1.ai.edit.EditScript | An edit script: one operation per line, the operation's name followed by name=value arguments. | 
EditSession |  | com.codename1.ai.edit.EditSession | A photo, design or video being edited, and the operations that can edit it. | 
Embedding |  | com.codename1.ai.Embedding | One vector returned by an embedding provider. | 
EmbeddingRequest |  | com.codename1.ai.EmbeddingRequest | Request payload for LlmClient#embed(EmbeddingRequest). | 
EmbeddingResponse |  | com.codename1.ai.EmbeddingResponse | Immutable provider response containing embeddings, token accounting, and the model name reported by the service. | 
Face |  | com.codename1.ai.vision.Face | Portable face observation. | 
FaceDetector | face detection, ML Kit face | com.codename1.ai.vision.FaceDetector | Finds faces, their bounding boxes, their head angles, and -- where the backend supports it -- whether they are smiling. | references/ai-and-speech.md
FaceLandmarks |  | com.codename1.ai.vision.FaceLandmarks | The keys Face#getLandmarks() uses, as constants instead of literals. | 
GenerateImageRequest |  | com.codename1.ai.GenerateImageRequest | Request payload for ImageGenerator#generate(GenerateImageRequest). | 
GuardFinding |  | com.codename1.ai.guard.GuardFinding | One thing a GuardRule noticed. | 
GuardInput |  | com.codename1.ai.guard.GuardInput | The text a GuardRule is inspecting, and where it reports. | 
GuardResult |  | com.codename1.ai.guard.GuardResult | The outcome of PromptGuard#check(String, GuardSource). | 
GuardRule |  | com.codename1.ai.guard.GuardRule | One check in a PromptGuard pipeline. | 
GuardRules |  | com.codename1.ai.guard.GuardRules | The built-in GuardRules. | 
GuardSource |  | com.codename1.ai.guard.GuardSource | Where a piece of text came from, which decides how much it is trusted. | 
GuardVerdict |  | com.codename1.ai.guard.GuardVerdict | What PromptGuard decided about one piece of text. | 
ImageGenerator | image generation, DALL-E, text to image | com.codename1.ai.ImageGenerator | Cloud-first image generation. | references/ai-and-speech.md
ImageLabel |  | com.codename1.ai.vision.ImageLabel | Portable ranked image-classification label. | 
ImageLabeler |  | com.codename1.ai.vision.ImageLabeler | Classifies what an image contains, as ranked labels with confidences. | 
ImagePart |  | com.codename1.ai.ImagePart | Image content within a multimodal ChatMessage. | 
ImglyCoDesign |  | com.codename1.ai.edit.ImglyCoDesign | Edits designs with IMG.LY's CoDesign engine on IMG.LY's runtime, under your IMG.LY license. | 
InferenceException |  | com.codename1.ai.inference.InferenceException | Reports model validation, delegate selection, allocation, or invocation failures from the portable inference API. | 
InferenceOptions |  | com.codename1.ai.inference.InferenceOptions | Configures how a reusable InferenceSession is created. | 
InferenceSession | TensorFlow Lite, TFLite, Core ML, ONNX, run ML model, inference | com.codename1.ai.inference.InferenceSession | Reusable, native on-device session for a TensorFlow Lite model. | 
InMemoryVectorStore |  | com.codename1.ai.rag.InMemoryVectorStore | A VectorStore in memory, searched by a flat cosine scan. | 
KnowledgeBase | rag, retrieval augmented generation, help center search, faq search, bm25, knowledge base | com.codename1.ai.rag.KnowledgeBase | Documents a model answers from: retrieval-augmented generation. | 
LanguageBackend |  | com.codename1.ai.language.LanguageBackend | Identifies a native language-service implementation. | 
LanguageBackends |  | com.codename1.ai.language.LanguageBackends | Selects native backends for language identification, translation, and Smart Reply. | 
LanguageCandidate |  | com.codename1.ai.language.LanguageCandidate | One ranked BCP-47 language candidate returned by LanguageIdentifier#identify(String, LanguageOptions). | 
LanguageIdentifier |  | com.codename1.ai.language.LanguageIdentifier | Identifies possible languages entirely on device. | 
LanguageOptions |  | com.codename1.ai.language.LanguageOptions | Reusable options shared by language identification, translation, and Smart Reply operations. | 
LlmAccount |  | com.codename1.ai.LlmAccount | An AI model as a com.codename1.messaging.MessagingAccount, so a chat with a model is one more conversation next to mail and chat accounts. | 
LlmChatBinding |  | com.codename1.ai.LlmChatBinding | Convenience wiring that turns a ChatView into an LLM-driven chat surface in one call. | 
LlmClient | LLM, chatbot, OpenAI, ChatGPT, Anthropic, Claude API, Gemini, Ollama, langchain, chat completion, streaming tokens, function calling, tool calling | com.codename1.ai.LlmClient | Provider-agnostic chat / embeddings client. | references/ai-and-speech.md
LlmEndpoint |  | com.codename1.ai.LlmEndpoint | A blocking call to an OpenAI-compatible model endpoint, the same on a device and on the backend. | 
LlmException |  | com.codename1.ai.LlmException | The single checked-error type raised by LlmClient. | 
LocalLlmClient | local LLM, llama.cpp, offline model | com.codename1.ai.LocalLlmClient | An LlmClient that runs a GGUF model on the device with llama.cpp. | references/ai-and-speech.md
MediaEditor | photo editor, video editor, image editing agent, crop rotate filters | com.codename1.ai.edit.MediaEditor | A ready-made photo and video editor over an EditSession: the canvas, undo and redo, panels for adjustments, filters (with previews), crop and rotation, text and AI tools, a prompt bar that hands requests to an EditAge... | 
MessagePart |  | com.codename1.ai.MessagePart | A single content fragment within a ChatMessage. | 
ModelCache |  | com.codename1.ai.inference.ModelCache | Downloads a large model into app-private storage and exposes it as a file-backed ModelSource. | 
ModelManager |  | com.codename1.ai.ModelManager | Downloadable on-device models: a catalog, resumable downloads checked against a SHA-256, a storage quota, and a LocalLlmClient for any installed model. | 
ModelSource |  | com.codename1.ai.inference.ModelSource | Describes where an InferenceSession should obtain a .tflite model. | 
Pose |  | com.codename1.ai.vision.Pose | Portable body-pose result. | 
PoseDetector |  | com.codename1.ai.vision.PoseDetector | Locates body joints, for rep counting, form feedback, or gesture input. | 
PoseLandmarks |  | com.codename1.ai.vision.PoseLandmarks | The joint names Pose.Landmark#getName() reports, as constants instead of literals. | 
PromptGuard |  | com.codename1.ai.guard.PromptGuard | Defends a server-side model call against prompt injection. | 
PromptTemplate |  | com.codename1.ai.PromptTemplate | Trivial {placeholder} substitution. | 
ResponseFormat |  | com.codename1.ai.ResponseFormat | Constrains the model's output format. | 
RetryPolicy |  | com.codename1.ai.RetryPolicy | Decides whether and how long to wait before retrying a failed LlmClient call. | 
RewriteStyle |  | com.codename1.ai.RewriteStyle | The style SystemLlmClient#rewrite(String, RewriteStyle) rewrites a text in. | 
Role |  | com.codename1.ai.Role | Author of a ChatMessage. | 
SafetyFilter |  | com.codename1.ai.SafetyFilter | Pre-flight gate that inspects messages before they're sent to the model. | 
ScoredChunk |  | com.codename1.ai.rag.ScoredChunk | A Chunk with how well it matched a query. | 
SegmentationMask |  | com.codename1.ai.vision.SegmentationMask | Dense per-pixel foreground confidence mask. | 
SelfieSegmenter |  | com.codename1.ai.vision.SelfieSegmenter | Separates a person from the background, for background replacement or blur. | 
SmartReply |  | com.codename1.ai.language.SmartReply | Produces short reply suggestions for a chronological conversation without uploading its messages. | 
SmartReplyMessage |  | com.codename1.ai.language.SmartReplyMessage | One message supplied to the on-device smart-reply model. | 
StreamingListener |  | com.codename1.ai.StreamingListener | Callback for LlmClient#chatStream. | 
SystemLlmClient | on-device LLM, Apple Intelligence, Foundation Models, Gemini Nano | com.codename1.ai.SystemLlmClient | An LlmClient backed by the language model the operating system ships: Apple's Foundation Models (Apple Intelligence) on iOS and macOS, and Gemini Nano through ML Kit GenAI on Android. | references/ai-and-speech.md
SystemLlmFeature |  | com.codename1.ai.SystemLlmFeature | The capabilities of an operating system language model, each of which a device may or may not have. | 
SystemLlmStatus |  | com.codename1.ai.SystemLlmStatus | What the operating system's own language model can do on this device, for one SystemLlmFeature. | 
Tensor |  | com.codename1.ai.inference.Tensor | Immutable named tensor passed to or returned from an inference session. | 
TensorInfo |  | com.codename1.ai.inference.TensorInfo | Immutable metadata for one model input or output. | 
TensorType |  | com.codename1.ai.inference.TensorType | Tensor element types supported by the portable LiteRT contract. | 
TextPart |  | com.codename1.ai.TextPart | A plain-text fragment of a ChatMessage. | 
TextRecognitionResult |  | com.codename1.ai.vision.TextRecognitionResult | OCR output containing the complete recognized text and portable block-level geometry. | 
TextRecognizer | OCR, text recognition, ML Kit text, Vision framework text | com.codename1.ai.vision.TextRecognizer | Reads the text in an image. | references/ai-and-speech.md
TextScript |  | com.codename1.ai.vision.TextScript | Writing system selectors for TextRecognizer. | 
Tokenizer |  | com.codename1.ai.Tokenizer | Rough best-effort token counting. | 
Tool |  | com.codename1.ai.Tool | A function the model can call. | 
ToolCall |  | com.codename1.ai.ToolCall | A tool/function invocation produced by the model. | 
ToolChoice |  | com.codename1.ai.ToolChoice | Controls how aggressively the model will call tools. | 
ToolHandler |  | com.codename1.ai.ToolHandler | Executor backing a Tool. | 
ToolLoop |  | com.codename1.ai.ToolLoop | Runs a chat with tools to completion: sends the request, executes every tool call the model makes, sends the results back and repeats until the model answers without calling a tool. | 
ToolResultPart |  | com.codename1.ai.ToolResultPart | The result of a tool invocation, sent back to the model so it can continue reasoning. | 
Translator | translate text, on-device translation, ML Kit translate | com.codename1.ai.language.Translator | Translates text on device with lazily installed language-pair models. | 
Usage |  | com.codename1.ai.Usage | Token accounting returned by the provider. | 
VectorStore |  | com.codename1.ai.rag.VectorStore | Where a KnowledgeBase keeps its passages. | 
VideoClips |  | com.codename1.ai.edit.VideoClips | Video clips on the timeline of an ArtDocument. | 
VideoExporter |  | com.codename1.ai.edit.VideoExporter | Renders a document's timeline to a video file: every frame is the document rendered by ArtRenderer with each clip showing its frame for that moment, and the clips' audio is mixed under it. | 
VisionAnalyzer |  | com.codename1.ai.vision.VisionAnalyzer | Reusable, closable on-device analyzer for still images or camera frames. | 
VisionBackend |  | com.codename1.ai.vision.VisionBackend | Identifies a vision implementation. | 
VisionBackends |  | com.codename1.ai.vision.VisionBackends | Vision backend selectors. | 
VisionCameraView |  | com.codename1.ai.vision.VisionCameraView | A live camera preview that runs an analyzer over its frames. | 
VisionException |  | com.codename1.ai.vision.VisionException | Failure reported by an on-device vision backend. | 
VisionFeature |  | com.codename1.ai.vision.VisionFeature | Features understood by the shared vision backend. | 
VisionImage |  | com.codename1.ai.vision.VisionImage | Immutable input for encoded still images or raw camera pixels. | 
VisionMetadata |  | com.codename1.ai.vision.VisionMetadata | Optional backend identity and backend-specific diagnostic strings attached to a vision result. | 
VisionOptions |  | com.codename1.ai.vision.VisionOptions | Common analyzer configuration. | 
VisionPipeline |  | com.codename1.ai.vision.VisionPipeline | Connects a camera frame stream to a reusable analyzer with keep-only-latest backpressure. | 
VisionPipelineListener |  | com.codename1.ai.vision.VisionPipelineListener | Receives live vision results and recoverable analysis failures on the EDT. | 
VisionPoint |  | com.codename1.ai.vision.VisionPoint | Immutable point in a normalized, top-left-origin coordinate space. | 
VisionRect |  | com.codename1.ai.vision.VisionRect | Immutable normalized rectangle using a top-left origin. | 
