# com.codename1.media

Public API in `com.codename1.media` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

AbstractMedia |  | com.codename1.media.AbstractMedia | An abstract base class for AsyncMedia. | 
AnalyserNode |  | com.codename1.media.audio.AnalyserNode | Exposes the recent signal and its spectrum for visualisation, passing its input through unchanged: the Web Audio AnalyserNode. | 
AsyncMedia |  | com.codename1.media.AsyncMedia | An interface for media elements that provides asynchronous pause and play functionality as well as support for state change events, so that interested parties can register to be notified when state changes between pla... | 
AudioBuffer |  | com.codename1.media.AudioBuffer | This class can be used to capture raw PCM data from the device's microphone. | 
AudioBufferSourceNode |  | com.codename1.media.audio.AudioBufferSourceNode | Plays AudioData, the Web Audio AudioBufferSourceNode. | 
AudioContext | Web Audio, audio graph, synthesizer, audio effects, oscillator | com.codename1.media.audio.AudioContext | Renders an audio graph to the device's speaker in real time, the Web Audio AudioContext. | 
AudioContextState |  | com.codename1.media.audio.AudioContextState | The life cycle state of an audio context. | 
AudioData |  | com.codename1.media.audio.AudioData | In-memory PCM audio: one float array per channel, samples nominally in the range -1 to 1. | 
AudioDestinationNode |  | com.codename1.media.audio.AudioDestinationNode | The end of every audio graph: the speaker for an AudioContext, the rendered AudioData for an OfflineAudioContext. | 
AudioEffects |  | com.codename1.media.AudioEffects | Small PCM effects that operate on AudioBuffer data. | 
AudioListener |  | com.codename1.media.audio.AudioListener | The position and orientation of the listener every PannerNode of a context is heard from, the Web Audio AudioListener. | 
AudioMixer |  | com.codename1.media.AudioMixer | Mixes multiple PCM tracks into a single AudioBuffer. | 
AudioNode |  | com.codename1.media.audio.AudioNode | A processing block of an audio graph, the Web Audio AudioNode. | 
AudioOutputPeer |  | com.codename1.media.audio.AudioOutputPeer | A platform audio output stream that pulls samples from an AudioRenderCallback. | 
AudioParam |  | com.codename1.media.audio.AudioParam | A value of an AudioNode that can be scheduled ahead of time and modulated by other nodes, the Web Audio AudioParam. | 
AudioParamDescriptor |  | com.codename1.media.audio.AudioParamDescriptor | Declares one AudioParam of an AudioProcessorNode, the Web Audio AudioParamDescriptor. | 
AudioProcessor |  | com.codename1.media.audio.AudioProcessor | Custom DSP in Java, the Codename One counterpart of the Web Audio AudioWorkletProcessor. | 
AudioProcessorNode |  | com.codename1.media.audio.AudioProcessorNode | Runs an AudioProcessor in the graph, the Web Audio AudioWorkletNode. | 
AudioRenderCallback |  | com.codename1.media.audio.AudioRenderCallback | Supplies the samples an AudioOutputPeer plays. | 
AudioScheduledSourceNode |  | com.codename1.media.audio.AudioScheduledSourceNode | A source node that is started and stopped at scheduled times, the Web Audio AudioScheduledSourceNode. | 
AutomationRate |  | com.codename1.media.audio.AutomationRate | Whether an AudioParam is computed for every sample or once per render quantum. | 
BaseAudioContext |  | com.codename1.media.audio.BaseAudioContext | What AudioContext (real time, to the speaker) and OfflineAudioContext (as fast as possible, to memory) share: the clock, the destination and the factory methods for every node, the Web Audio BaseAudioContext. | 
BiquadFilterNode |  | com.codename1.media.audio.BiquadFilterNode | A second order filter, the Web Audio BiquadFilterNode: low and high pass, band pass, shelves, peaking, notch and all pass. | 
BiquadFilterType |  | com.codename1.media.audio.BiquadFilterType | The response of a BiquadFilterNode. | 
Cast |  | com.codename1.media.Cast | Sends media to a TV or speaker: discovers routes, shows the route picker and controls the remote session. | 
ChannelCountMode |  | com.codename1.media.audio.ChannelCountMode | How an AudioNode decides the number of channels it mixes its inputs to, matching the Web Audio ChannelCountMode enumeration. | 
ChannelInterpretation |  | com.codename1.media.audio.ChannelInterpretation | How channels are up-mixed or down-mixed when a connection has a different number of channels than the input it feeds, matching the Web Audio ChannelInterpretation enumeration. | 
ChannelMergerNode |  | com.codename1.media.audio.ChannelMergerNode | Merges mono inputs into one output with a channel per input, the Web Audio ChannelMergerNode. | 
ChannelSplitterNode |  | com.codename1.media.audio.ChannelSplitterNode | Splits the channels of its input into mono outputs, the Web Audio ChannelSplitterNode. | 
com.codename1.media |  | com.codename1.media | Video and Audio playback support are handled within this package using the com.codename1.media.Media & com.codename1.media.MediaManager APIs. | 
com.codename1.media.audio |  | com.codename1.media.audio | A real-time and offline audio graph modelled on the W3C Web Audio API. | 
CompletionAwareSoundPoolPeer |  | com.codename1.media.CompletionAwareSoundPoolPeer | An optional capability a SoundPoolPeer may implement to report when its voices finish playing. | 
ConstantSourceNode |  | com.codename1.media.audio.ConstantSourceNode | A mono source whose output is #getOffset(), the Web Audio ConstantSourceNode. | 
ConvolverNode |  | com.codename1.media.audio.ConvolverNode | Convolves its input with an impulse response, for reverb and cabinet or room simulation: the Web Audio ConvolverNode. | 
DelayNode |  | com.codename1.media.audio.DelayNode | Delays its input by #getDelayTime(), the Web Audio DelayNode. | 
DistanceModelType |  | com.codename1.media.audio.DistanceModelType | How a PannerNode attenuates a source with distance, using its refDistance, maxDistance and rolloffFactor. | 
DrmConfig |  | com.codename1.media.DrmConfig | How a StreamRequest obtains the keys of a protected stream: the scheme, the license server URL, and whatever that server needs to authorize the request. | 
DrmScheme |  | com.codename1.media.DrmScheme | A content protection scheme a StreamRequest can ask the platform player to honour. | 
DynamicsCompressorNode |  | com.codename1.media.audio.DynamicsCompressorNode | Lowers the volume of loud passages so the mix stays clear of clipping: the Web Audio DynamicsCompressorNode. | 
GainNode |  | com.codename1.media.audio.GainNode | Multiplies its input by #getGain(), the Web Audio GainNode. | 
GoogleCast | Chromecast, Google Cast, cast video | com.codename1.media.GoogleCast | A Google Cast (Chromecast) session. | 
IIRFilterNode |  | com.codename1.media.audio.IIRFilterNode | A general infinite impulse response filter with fixed coefficients, the Web Audio IIRFilterNode. | 
Media |  | com.codename1.media.Media | Media control interface allows for media playback, recording. | 
MediaLibrary |  | com.codename1.media.MediaLibrary | Saves images and videos to the device photo gallery: Photos on iOS and the shared media collection on Android. | 
MediaManager | play audio, play video, MediaPlayer, ExoPlayer, AVPlayer, audio recorder, video_player, just_audio | com.codename1.media.MediaManager | Allow us to create com.codename1.media.Media objects using String URI's or with a stream to the media data. | 
MediaMetaData |  | com.codename1.media.MediaMetaData | MetaData for use by RemoteControlListener to provide information about the currently playing background media on the device's lock screen. | 
MediaRecorderBuilder |  | com.codename1.media.MediaRecorderBuilder | A builder class to generate a Media recorder with specific settings. | 
MicrophoneSourceNode |  | com.codename1.media.audio.MicrophoneSourceNode | Live captured audio as a graph source, the Codename One counterpart of the Web Audio MediaStreamAudioSourceNode for a microphone. | 
OfflineAudioContext |  | com.codename1.media.audio.OfflineAudioContext | Renders an audio graph to memory as fast as the device can, the Web Audio OfflineAudioContext. | 
OscillatorNode |  | com.codename1.media.audio.OscillatorNode | A band-limited periodic waveform, the Web Audio OscillatorNode. | 
OscillatorType |  | com.codename1.media.audio.OscillatorType | The waveform an OscillatorNode generates. | 
OverSampleType |  | com.codename1.media.audio.OverSampleType | How much a WaveShaperNode oversamples while it applies its curve: the Web Audio "none", "2x" and "4x". | 
PannerNode |  | com.codename1.media.audio.PannerNode | Positions a source in 3D space relative to the context's AudioListener, the Web Audio PannerNode. | 
PanningModel |  | com.codename1.media.audio.PanningModel | How a PannerNode places a source in the stereo output. | 
PeriodicWave |  | com.codename1.media.audio.PeriodicWave | A custom oscillator waveform given by its Fourier coefficients, the Web Audio PeriodicWave. | 
PictureInPicture | picture in picture, PiP, floating video | com.codename1.media.PictureInPicture | Picture in picture: shrinks the app into a floating window while video keeps playing, so the user can work in another app. | 
RecognitionCallback |  | com.codename1.media.RecognitionCallback | Listener for SpeechRecognizer results. | 
RecognitionOptions |  | com.codename1.media.RecognitionOptions | Tuning knobs for SpeechRecognizer. | 
RemoteControlListener |  | com.codename1.media.RemoteControlListener | A base class that is meant to be overridden to implement functionality that responds to the device's remote control for media playback. | 
SoundPoolPeer |  | com.codename1.media.SoundPoolPeer | Low level service provider interface backing com.codename1.gaming.SoundPool. | 
SpeechRecognizer | speech recognition, voice input, speech to text, SFSpeechRecognizer, SpeechRecognizer android, dictation | com.codename1.media.SpeechRecognizer | On-device speech-to-text. | references/ai-and-speech.md
StereoPannerNode |  | com.codename1.media.audio.StereoPannerNode | Places mono or stereo input in the stereo field with an equal-power law, the Web Audio StereoPannerNode. | 
StreamRequest |  | com.codename1.media.StreamRequest | Describes an adaptive (HLS) or progressive video stream, optionally protected by DRM, and creates the platform player for it. | 
TextToSpeech | text to speech, TTS, speak text, AVSpeechSynthesizer, flutter_tts | com.codename1.media.TextToSpeech | Speaks text aloud using the platform's built-in synthesizer. | references/ai-and-speech.md
TimedRecognitionCallback |  | com.codename1.media.TimedRecognitionCallback | Caption-aware SpeechRecognizer callback. | 
Transcriber |  | com.codename1.media.Transcriber | Provider-pluggable file transcriber. | 
TranscriptionRequest |  | com.codename1.media.TranscriptionRequest | File transcription request shared by transcription providers. | 
TranscriptionResult |  | com.codename1.media.TranscriptionResult | A complete transcription: plain text plus the timed segments needed for captions. | 
TranscriptionSegment |  | com.codename1.media.TranscriptionSegment | One timed transcript span. | 
TtsOptions |  | com.codename1.media.TtsOptions | Tuning knobs for TextToSpeech#speak(String, TtsOptions). | 
VideoCodec |  | com.codename1.media.VideoCodec | Describes a single codec made available by the underlying platform, as returned by VideoIO#getAvailableEncoders() and VideoIO#getAvailableDecoders(). | 
VideoFrame |  | com.codename1.media.VideoFrame | A single decoded video frame produced by a VideoReader. | 
VideoIO |  | com.codename1.media.VideoIO | Low level video encoding and decoding using the platform's native codecs. | 
VideoReader |  | com.codename1.media.VideoReader | Decodes an existing video clip into individual RGBA frames and PCM audio. | 
VideoWriter |  | com.codename1.media.VideoWriter | Encodes application supplied frames and audio into a video file using the platform's native codecs. | 
VideoWriterBuilder |  | com.codename1.media.VideoWriterBuilder | A fluent builder describing how a video file should be encoded. | 
VoiceCompletionListener |  | com.codename1.media.VoiceCompletionListener | Low-level callback a SoundPoolPeer fires when one of its voices finishes. | 
WaveShaperNode |  | com.codename1.media.audio.WaveShaperNode | Applies a transfer curve to every sample, for distortion and saturation: the Web Audio WaveShaperNode. | 
WAVWriter |  | com.codename1.media.WAVWriter | A class that can write raw PCM data to a WAV file. | 
