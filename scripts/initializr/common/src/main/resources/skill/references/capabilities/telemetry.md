# com.codename1.telemetry

Public API in `com.codename1.telemetry` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.telemetry |  | com.codename1.telemetry | OpenTelemetry tracing for the app, exported over OTLP/HTTP. | 
Telemetry | OpenTelemetry, tracing, spans, APM | com.codename1.telemetry.Telemetry | OpenTelemetry tracing for the app: every network request is a span, and carries W3C trace context to the server it reaches, so the app's request and the backend's handling of it are one trace. | 
TelemetryConfig |  | com.codename1.telemetry.TelemetryConfig | Where Telemetry sends spans, and how. | 
TelemetrySpan |  | com.codename1.telemetry.TelemetrySpan | One timed operation in a distributed trace. | 
