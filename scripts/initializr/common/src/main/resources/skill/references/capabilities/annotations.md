# com.codename1.annotations

Public API in `com.codename1.annotations` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Android |  | com.codename1.annotations.buildhints.Android | Android build hints, checked by the compiler. | 
AndroidMinSdk |  | com.codename1.annotations.buildhints.AndroidMinSdk | The Android API level an app runs on at the lowest. | 
AppIntent |  | com.codename1.annotations.AppIntent | Exposes a capability of your application to the system: Siri, Spotlight, the Shortcuts app, an Android launcher shortcut, a widget button, or a language model. | 
Async | @Async, async method, run off EDT | com.codename1.annotations.Async | Helper annotations for asynchronous computation. | 
Bind |  | com.codename1.annotations.Bind | Pairs a @Bindable field with the component it should mirror. | 
Bindable | @Bindable, generated binding, form binding annotation | com.codename1.annotations.Bindable | Marks a POJO or PropertyBusinessObject as a target for the component binding processor. | references/binding-and-validation.md
Body |  | com.codename1.annotations.rest.Body | Marks an interface method parameter as the request body. | 
Build |  | com.codename1.annotations.buildhints.Build | Build hints that are not specific to one platform. | 
CascadeType |  | com.codename1.annotations.db.CascadeType | Operations propagated from an entity to its related entities. | 
Column |  | com.codename1.annotations.Column | Renames or constrains an @Entity field's column. | 
com.codename1.annotations |  | com.codename1.annotations | Codename One specific Java annotations used by the build pipeline and the ParparVM bytecode translator to mark methods and classes for special treatment -- e.g. | 
com.codename1.annotations.buildhints |  | com.codename1.annotations.buildhints | (package) | 
com.codename1.annotations.db |  | com.codename1.annotations.db | Mapping annotations for managed database persistence. | 
com.codename1.annotations.graphql |  | com.codename1.annotations.graphql | Annotations for declaring type safe GraphQL clients. | 
com.codename1.annotations.grpc |  | com.codename1.annotations.grpc | gRPC-Web client annotations. | 
com.codename1.annotations.rest |  | com.codename1.annotations.rest | Annotations for declaring type safe REST clients. | 
com.codename1.annotations.settings |  | com.codename1.annotations.settings | Annotations that declare application settings. | 
Concrete |  | com.codename1.annotations.Concrete | Indicates that a class has a known concrete implementation that ParparVM can target directly in native (C/Objective-C) pipelines. | 
Convert |  | com.codename1.annotations.db.Convert | A public no-arg converter for a basic field; converters also receive null values. | 
Cookie |  | com.codename1.annotations.rest.Cookie | Binds an interface method parameter to a Cookie request-header entry. | 
DbTransient |  | com.codename1.annotations.DbTransient | Excludes an @Entity field from the generated table. | 
DELETE |  | com.codename1.annotations.rest.DELETE | HTTP DELETE request. | 
DesktopBuild |  | com.codename1.annotations.buildhints.DesktopBuild | Desktop build hints, checked by the compiler. | 
DesktopTitleBar |  | com.codename1.annotations.buildhints.DesktopTitleBar | Accepted values of the desktop.titleBar build hint. | 
DisableDebugInfo |  | com.codename1.annotations.DisableDebugInfo | Marks a method so ParparVM omits emitted debug line information. | 
DisableNullChecksAndArrayBoundsChecks |  | com.codename1.annotations.DisableNullChecksAndArrayBoundsChecks | Marks a method so ParparVM omits emitted null and array bounds checks. | 
DiscriminatorValue |  | com.codename1.annotations.db.DiscriminatorValue | The persistent discriminator for a concrete class in an entity hierarchy. | 
ElementCollection |  | com.codename1.annotations.db.ElementCollection | Mapping for an owned collection of scalar values. | 
Email |  | com.codename1.annotations.Email | Requires the component value to be a syntactically valid e-mail address. | 
Embeddable |  | com.codename1.annotations.db.Embeddable | A reusable value object whose scalar fields are stored in its owner table. | 
Embedded |  | com.codename1.annotations.db.Embedded | Flattens an embeddable value into the owner table using a field-name prefix. | 
EmbeddedId |  | com.codename1.annotations.db.EmbeddedId | Flattens an embeddable identifier into the owner table using a field-name prefix. | 
Entity | @Entity, database entity, table mapping | com.codename1.annotations.Entity | Marks a POJO or PropertyBusinessObject as a persistent entity, in the app and on the Codename One backend alike. | 
EntityId |  | com.codename1.annotations.EntityId | The stable identifier of an IntentEntity instance. | 
EntityImage |  | com.codename1.annotations.EntityImage | The thumbnail for an IntentEntity instance, on a member returning com.codename1.ui.EncodedImage. | 
EntityQuery |  | com.codename1.annotations.EntityQuery | Marks a public static method as one of an IntentEntity's lookups. | 
EntitySubtitle |  | com.codename1.annotations.EntitySubtitle | The secondary line shown under the EntityTitle. | 
EntityTitle |  | com.codename1.annotations.EntityTitle | The primary line shown for an IntentEntity instance in a picker or a search result. | 
ExistIn |  | com.codename1.annotations.ExistIn | Requires the component value to be one of an allowed list of strings. | 
FetchType |  | com.codename1.annotations.db.FetchType | Controls when a mapped relationship is loaded. | 
FileAccess |  | com.codename1.annotations.buildhints.FileAccess | How a sandboxed macOS application may reach files the user chooses. | 
Fused |  | com.codename1.annotations.Fused | Marks a class whose constructor-created primitive-array fields are fully ENCAPSULATED, letting ParparVM allocate each instance TOGETHER with those arrays as a single heap block ("fused object"): one allocation instead... | 
GeneratedValue |  | com.codename1.annotations.db.GeneratedValue | Overrides the legacy Id.autoIncrement strategy for this identifier. | 
GenerationType |  | com.codename1.annotations.db.GenerationType | Identifier generation strategies for a single identifier field. | 
GET |  | com.codename1.annotations.rest.GET | HTTP GET request. | 
GraphQLClient | GraphQL, Apollo client, graphql query | com.codename1.annotations.graphql.GraphQLClient | Marks an interface as a GraphQL client that the build-time annotation processor wires up to a generated implementation. | references/api-clients.md
GrpcClient | gRPC, protobuf client, grpc-web | com.codename1.annotations.grpc.GrpcClient | Marks an interface as a gRPC client that the build-time annotation processor wires up to a generated implementation: gRPC-Web in an application, native gRPC over HTTP/2 in a backend. | references/api-clients.md
HardenControlFlow |  | com.codename1.annotations.buildhints.HardenControlFlow | Accepted values of the harden.controlFlow build hint. | 
Hardening |  | com.codename1.annotations.buildhints.Hardening | App hardening build hints, checked by the compiler. | 
HardenLevel |  | com.codename1.annotations.buildhints.HardenLevel | Accepted values of the harden.level build hint. | 
HardenStrings |  | com.codename1.annotations.buildhints.HardenStrings | Accepted values of the harden.strings build hint. | 
Header |  | com.codename1.annotations.rest.Header | Binds an interface method parameter to an HTTP request header. | 
Hint |  | com.codename1.annotations.buildhints.Hint | What a build hint attribute is, beyond what its Java signature already says. | 
HintKind |  | com.codename1.annotations.buildhints.HintKind | What a String build hint really holds. | 
HintUnset |  | com.codename1.annotations.buildhints.HintUnset | Marks the enum constant that means "nothing was chosen". | 
HintValue |  | com.codename1.annotations.buildhints.HintValue | What an enum constant is called on the wire. | 
Id |  | com.codename1.annotations.Id | Designates the primary-key field of an @Entity. | 
Index |  | com.codename1.annotations.db.Index | Database index over mapped field names, declared on an entity. | 
Inheritance |  | com.codename1.annotations.db.Inheritance | Stores an entity hierarchy in one table with an immutable discriminator. | 
InstallLocation |  | com.codename1.annotations.buildhints.InstallLocation | Accepted values of the android.installLocation build hint. | 
IntentEntity |  | com.codename1.annotations.IntentEntity | Marks one of your application's own nouns -- an order, a playlist, a saved route -- as something the system can name, list, search and hand back to an AppIntent. | 
IntentParam |  | com.codename1.annotations.IntentParam | Names and describes one parameter of an AppIntent handler. | 
Ios |  | com.codename1.annotations.buildhints.Ios | iOS build hints, checked by the compiler. | 
IosDependencyManager |  | com.codename1.annotations.buildhints.IosDependencyManager | Accepted values of the ios.dependencyManager build hint. | 
IosPrivacy |  | com.codename1.annotations.buildhints.IosPrivacy | iOS Info.plist privacy usage descriptions. | 
IosProjectType |  | com.codename1.annotations.buildhints.IosProjectType | Accepted values of the ios.project_type build hint. | 
IosThemeGeneration |  | com.codename1.annotations.buildhints.IosThemeGeneration | Which iOS design generation the modern theme targets. | 
IosXcodeVersion |  | com.codename1.annotations.buildhints.IosXcodeVersion | Which Xcode the build server compiles an iOS build with. | 
JavaScriptDetached |  | com.codename1.annotations.JavaScriptDetached | Marks a void method whose callers never wait for it to finish, so the JavaScript port may let it finish later. | 
JoinColumn |  | com.codename1.annotations.db.JoinColumn | Foreign key column on the owning table. | 
JoinTable |  | com.codename1.annotations.db.JoinTable | Join table and key column names for an owning to-many association. | 
JsonAdapter |  | com.codename1.annotations.JsonAdapter | Hands a type's JSON form to the application's own JsonTypeAdapter. | 
JsonCreator |  | com.codename1.annotations.JsonCreator | The constructor, or static factory method, that builds an immutable class from JSON. | 
JsonFormat |  | com.codename1.annotations.JsonFormat | Picks the JSON shape a date or number field is written in. | 
JsonIgnore |  | com.codename1.annotations.JsonIgnore | Excludes a @Mapped field from the JSON projection. | 
JsonOmitNull |  | com.codename1.annotations.JsonOmitNull | Leaves a member that is null out of the JSON instead of writing null. | 
JsonProperty | JSON mapping, @SerializedName, @JsonProperty, CodingKeys, json annotation | com.codename1.annotations.JsonProperty | Names a field in the JSON form, and says how a body may spell it. | 
JsonStrict |  | com.codename1.annotations.JsonStrict | Refuses a body that carries a member this class does not declare. | 
JsonTypeAdapter |  | com.codename1.annotations.JsonTypeAdapter | Converts a value to and from its JSON form, for a field or class marked JsonAdapter. | 
Length |  | com.codename1.annotations.Length | Requires the component value to have at least min characters. | 
Lob |  | com.codename1.annotations.db.Lob | Marks a String, char[] or byte[] field as a large object, as JPA's @Lob does. | 
Mac |  | com.codename1.annotations.buildhints.Mac | Native macOS build hints, checked by the compiler. | 
ManyToMany |  | com.codename1.annotations.db.ManyToMany | Maps entity collection membership through a join table or an inverse mappedBy field. | 
ManyToOne |  | com.codename1.annotations.db.ManyToOne | Maps a single related entity using a foreign key on the owning table. | 
MapKey |  | com.codename1.annotations.db.MapKey | Uses a target attribute as the key of an entity relationship Map. | 
MapKeyColumn |  | com.codename1.annotations.db.MapKeyColumn | Names the key column of a scalar element-collection Map. | 
Mapped |  | com.codename1.annotations.Mapped | Marks a POJO or PropertyBusinessObject as a target for the build-time JSON / XML mapping processor. | 
MappedSuperclass |  | com.codename1.annotations.db.MappedSuperclass | Contributes inherited scalar and relationship mappings to concrete entities. | 
Migration |  | com.codename1.annotations.db.Migration | Marks a com.codename1.migration.JavaMigration the build should register beside the project's SQL migration files. | 
Mutation |  | com.codename1.annotations.graphql.Mutation | Declares a GraphQLClient method as a GraphQL mutation. | 
Numeric |  | com.codename1.annotations.Numeric | Requires the component value to parse as a number, optionally within a closed range. | 
OnDeviceDebug |  | com.codename1.annotations.buildhints.OnDeviceDebug | On-device debugging build hints for iOS and Android. | 
OneToMany |  | com.codename1.annotations.db.OneToMany | Maps a collection of related entities using a join table or an inverse mappedBy field. | 
OneToOne |  | com.codename1.annotations.db.OneToOne | Maps a single related entity with a unique owning foreign key, or an inverse mappedBy field. | 
OpenTelemetry |  | com.codename1.annotations.OpenTelemetry | Traces the app with OpenTelemetry: every network request becomes a span, and carries the W3C trace context to the server it reaches, so a tap in the app and the backend work it caused are one trace. | 
OrderBy |  | com.codename1.annotations.db.OrderBy | Orders a loaded entity collection by target attributes. | 
OrderColumn |  | com.codename1.annotations.db.OrderColumn | Persists the positions of elements in an owning List. | 
PATCH |  | com.codename1.annotations.rest.PATCH | HTTP PATCH request. | 
Path |  | com.codename1.annotations.rest.Path | Binds an interface method parameter to a {name} placeholder in the URL path declared on the verb annotation. | 
POST |  | com.codename1.annotations.rest.POST | HTTP POST request. | 
PostLoad |  | com.codename1.annotations.db.PostLoad | Invokes a public no-argument callback after an entity is loaded or refreshed. | 
PostPersist |  | com.codename1.annotations.db.PostPersist | Invokes a public no-argument callback after the entity insert succeeds, before commit. | 
PostRemove |  | com.codename1.annotations.db.PostRemove | Invokes a public no-argument callback after the entity row is deleted, before commit. | 
PostUpdate |  | com.codename1.annotations.db.PostUpdate | Invokes a public no-argument callback after the entity update succeeds, before commit. | 
Preference |  | com.codename1.annotations.settings.Preference | Makes a static field of a PreferenceGroup class an application setting. | 
PreferenceAction |  | com.codename1.annotations.settings.PreferenceAction | Makes a static method with no parameters of a PreferenceGroup class a button in the settings screen -- "Clear cache", "Send logs". | 
PreferenceGroup |  | com.codename1.annotations.settings.PreferenceGroup | Marks a class whose static fields annotated Preference, and static methods annotated PreferenceAction, are application settings. | 
PrePersist |  | com.codename1.annotations.db.PrePersist | Invokes a public no-argument callback before inserting a new entity during flush. | 
PreRemove |  | com.codename1.annotations.db.PreRemove | Invokes a public no-argument callback before the entity row is deleted during flush. | 
PreUpdate |  | com.codename1.annotations.db.PreUpdate | Invokes a public no-argument callback before a dirty entity update during flush. | 
ProtoEnum |  | com.codename1.annotations.grpc.ProtoEnum | Marks a Java enum as a Protocol Buffers enum. | 
ProtoField |  | com.codename1.annotations.grpc.ProtoField | Binds a ProtoMessage field to a protobuf field tag. | 
ProtoMessage |  | com.codename1.annotations.grpc.ProtoMessage | Marks a POJO (or Java 17+ record) as a Protocol Buffers message. | 
PUT |  | com.codename1.annotations.rest.PUT | HTTP PUT request. | 
Query |  | com.codename1.annotations.graphql.Query | Declares a GraphQLClient method as a GraphQL query. | 
Query |  | com.codename1.annotations.rest.Query | Binds an interface method parameter to a URL query-string entry. | 
Regex |  | com.codename1.annotations.Regex | Requires the component value to match a regular expression. | 
Required | @Required, @NotNull, @NotBlank, bean validation | com.codename1.annotations.Required | Marks a @Bind field whose component must hold a non-empty value. | references/binding-and-validation.md
RestClient | Retrofit interface, Feign client, declarative REST client, OpenAPI client, swagger client | com.codename1.annotations.rest.RestClient | Marks an interface as a REST client that the build-time annotation processor wires up to a generated network implementation. | references/api-clients.md
Route | route annotation, @Route, URL route to screen, deep link mapping | com.codename1.annotations.Route | Binds a Form class -- or a static method that returns a Form -- to a URL path so the framework can show it in response to a deep link. | 
RouteParam |  | com.codename1.annotations.RouteParam | Binds a constructor or static-factory parameter to a path variable or query parameter from an incoming deep link. | 
Rpc |  | com.codename1.annotations.grpc.Rpc | Binds a method to a gRPC RPC: a GrpcClient interface method in an application or a backend, or a method of a backend @GrpcService. | 
SettingVisibility |  | com.codename1.annotations.settings.SettingVisibility | Who sees a Preference in the generated settings screen. | 
Subscription |  | com.codename1.annotations.graphql.Subscription | Declares a GraphQLClient method as a GraphQL subscription, streamed over a WebSocket using the graphql-transport-ws protocol. | 
SyncConflict |  | com.codename1.annotations.db.SyncConflict | What happens when a device and the server changed the same field of a Synced entity independently. | 
Synced | offline entity, replicated entity, syncable table, conflict resolution, last write wins, field level merge | com.codename1.annotations.db.Synced | Keeps an entity in step between the devices that use it and the server. | references/offline-sync.md
SyncedFile |  | com.codename1.annotations.db.SyncedFile | Marks a String field of a @Synced entity that refers to a file: a photo, a signature, a recording. | 
Temporal |  | com.codename1.annotations.db.Temporal | Stores a java.util.Date, java.time.Instant, LocalDate or LocalDateTime field in a native date or timestamp column instead of the portable default, a number in an integer column: epoch milliseconds, or epoch days for a... | 
TemporalType |  | com.codename1.annotations.db.TemporalType | The native column a Temporal java.util.Date field is stored in. | 
ThemeMode |  | com.codename1.annotations.buildhints.ThemeMode | The look a build asks the platform for. | 
Toggle |  | com.codename1.annotations.buildhints.Toggle | A build hint the build server reads as true or false, plus the state of not having said either. | 
Url |  | com.codename1.annotations.Url | Requires the component value to be a syntactically valid URL (http, https, ftp, or file scheme). | 
Validate |  | com.codename1.annotations.Validate | Escape hatch for the validation annotation set: points the component at a hand-written com.codename1.ui.validation.Constraint implementation. | 
Var |  | com.codename1.annotations.graphql.Var | Binds a GraphQLClient method parameter to a GraphQL operation variable. | 
Version |  | com.codename1.annotations.db.Version | An int or long counter maintained by a managed session for optimistic locking. | 
WebExtension |  | com.codename1.annotations.buildhints.WebExtension | The browser extension of a JavaScript build, checked by the compiler. | 
XmlAttribute |  | com.codename1.annotations.XmlAttribute | Promotes a @Mapped field to an XML attribute on the parent element rather than a nested child element. | 
XmlElement |  | com.codename1.annotations.XmlElement | Renames a @Mapped field in the XML projection. | 
XmlRoot |  | com.codename1.annotations.XmlRoot | Names the root XML element produced for a @Mapped class. | 
XmlTransient |  | com.codename1.annotations.XmlTransient | Excludes a @Mapped field from the XML projection. | 
