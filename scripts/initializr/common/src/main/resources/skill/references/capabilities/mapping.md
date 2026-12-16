# com.codename1.mapping

Public API in `com.codename1.mapping` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.mapping |  | com.codename1.mapping | Runtime entry points for the build-time JSON / XML mapping framework. | 
JsonValues |  | com.codename1.mapping.JsonValues | Conversions the generated @Mapped mappers share: the lenient readers for @JsonFormat fields, ISO-8601 dates computed by arithmetic, and the path prefixing of a nested failure. | 
Mapper | Gson, Jackson, Moshi, kotlinx.serialization, object mapping, JSON to object, ObjectMapper, data class mapping, serialize object to json | com.codename1.mapping.Mapper | Runtime contract a build-time-generated mapper implements for one @Mapped class. | 
Mappers |  | com.codename1.mapping.Mappers | Public entry point for the build-time JSON / XML mapping framework. | 
