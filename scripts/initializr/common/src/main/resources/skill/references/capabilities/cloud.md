# com.codename1.cloud

Public API in `com.codename1.cloud` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

BindTarget |  | com.codename1.cloud.BindTarget | Allows binding arbitrary components to data storage | 
CloudHttp |  | com.codename1.cloud.CloudHttp | Helpers shared by the REST clients: JSON bodies and the response handlers. | 
CloudHttpException |  | com.codename1.cloud.CloudHttpException | A failed request to a cloud REST service, with the HTTP status and the response body the service sent. | 
CloudHttpTransport |  | com.codename1.cloud.CloudHttpTransport | A binary HTTP transport for the REST clients in com.codename1.cloud: Firebase Storage, Supabase and the Places providers. | 
com.codename1.cloud |  | com.codename1.cloud | Cloud services: remote configuration, and the legacy property-binding hook. | 
com.codename1.cloud.firebase |  | com.codename1.cloud.firebase | Cloud Firestore over REST in pure Java: documents, structured queries, batched writes and live snapshot listeners. | 
com.codename1.cloud.supabase |  | com.codename1.cloud.supabase | A Supabase client in pure Java: PostgREST queries, GoTrue email and password auth with a persisted session, Storage buckets and Realtime database changes over the core WebSocket client. | 
ConnectionRequestHttpTransport |  | com.codename1.cloud.ConnectionRequestHttpTransport | The default CloudHttpTransport, built on ConnectionRequest and the NetworkManager queue. | 
DocumentReference |  | com.codename1.cloud.firebase.DocumentReference | A pointer to another document, stored by Firestore as a referenceValue. | 
DocumentSnapshot |  | com.codename1.cloud.firebase.DocumentSnapshot | An immutable copy of one Firestore document as the server returned it. | 
FirebaseAuthTokenProvider |  | com.codename1.cloud.firebase.FirebaseAuthTokenProvider | A TokenProvider backed by the FirebaseAuth singleton. | 
FirebaseRemoteConfigProvider |  | com.codename1.cloud.FirebaseRemoteConfigProvider | A RemoteConfigProvider for Firebase Remote Config, over the same REST endpoints the Firebase web SDK uses. | 
FirebaseStorage |  | com.codename1.cloud.firebase.FirebaseStorage | Cloud Storage for Firebase over its REST API, in pure Java. | 
Firestore | Firestore, Firebase database, cloud firestore, nosql cloud db | com.codename1.cloud.firebase.Firestore | A Cloud Firestore client over the REST API, in pure Java. | 
FirestoreException |  | com.codename1.cloud.firebase.FirestoreException | The error a Firestore or Remote Config request completes with when the server rejects it or cannot be reached. | 
FirestoreValues |  | com.codename1.cloud.firebase.FirestoreValues | Converts between plain Java values and the Firestore REST value encoding. | 
GeoPoint |  | com.codename1.cloud.firebase.GeoPoint | A latitude and longitude pair, stored by Firestore as a geoPointValue. | 
JsonUrlRemoteConfigProvider |  | com.codename1.cloud.JsonUrlRemoteConfigProvider | A RemoteConfigProvider that reads a flat JSON object from a URL, for self-hosted configuration. | 
ListenerRegistration |  | com.codename1.cloud.firebase.ListenerRegistration | A running snapshot listener. | 
PostgrestQuery |  | com.codename1.cloud.supabase.PostgrestQuery | A PostgREST query or write on one table, built with chained calls and sent by execute(). | 
Query |  | com.codename1.cloud.firebase.Query | Builds a Firestore structured query. | 
QuerySnapshot |  | com.codename1.cloud.firebase.QuerySnapshot | The state of a listened document or query, with the changes since the previous delivery. | 
RemoteConfig | remote config, feature flags, Firebase Remote Config, A/B config | com.codename1.cloud.RemoteConfig | Remote configuration and feature flags with defaults, a fetch cache and an explicit activation step. | 
RemoteConfigProvider |  | com.codename1.cloud.RemoteConfigProvider | A source of remote configuration values for RemoteConfig. | 
SnapshotListener |  | com.codename1.cloud.firebase.SnapshotListener | Receives live updates from Firestore#addSnapshotListener(Query, SnapshotListener). | 
Supabase | Supabase, postgrest, supabase auth | com.codename1.cloud.supabase.Supabase | A Supabase client in pure Java over the project's REST endpoints: PostgREST queries, GoTrue auth, Storage and Realtime. | 
SupabaseAuth |  | com.codename1.cloud.supabase.SupabaseAuth | Email and password auth against Supabase GoTrue. | 
SupabaseRealtime |  | com.codename1.cloud.supabase.SupabaseRealtime | Supabase Realtime over com.codename1.io.WebSocket: Phoenix channels with database change events (postgres_changes). | 
SupabaseSession |  | com.codename1.cloud.supabase.SupabaseSession | A signed-in Supabase user session: the access token, the refresh token and when the access token expires. | 
SupabaseStorage |  | com.codename1.cloud.supabase.SupabaseStorage | Supabase Storage: upload, download and remove objects in buckets, and build public URLs for public buckets. | 
TokenProvider |  | com.codename1.cloud.firebase.TokenProvider | Supplies the Firebase ID token that authenticates Firestore requests. | 
WebChannelParser |  | com.codename1.cloud.firebase.WebChannelParser | Splits a WebChannel response body into its framed arrays. | 
WriteBatch |  | com.codename1.cloud.firebase.WriteBatch | A group of writes applied atomically by Firestore#commit(WriteBatch). | 
