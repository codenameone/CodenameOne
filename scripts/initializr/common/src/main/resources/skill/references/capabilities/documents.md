# com.codename1.documents

Public API in `com.codename1.documents` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.documents |  | com.codename1.documents | Exposes an app's documents to the system file browser -- the Files app on iOS and the storage picker on Android -- so its content is browsable, and openable by other apps, without the app being launched. | 
com.codename1.documents.spi |  | com.codename1.documents.spi | The platform seam of the document provider framework. | 
DocumentIndexSerializer |  | com.codename1.documents.DocumentIndexSerializer | Converts a published document tree to and from the index.json the platform readers consume. | 
DocumentNode |  | com.codename1.documents.DocumentNode | One entry in the tree an app publishes through DocumentProvider: a folder or a file, as the system file browser will show it. | 
DocumentProvider |  | com.codename1.documents.DocumentProvider | The static entry point for exposing your app's documents to the system file browser: the Files app on iOS, the storage picker on Android. | 
DocumentProviderBridge |  | com.codename1.documents.spi.DocumentProviderBridge | The platform seam of the document provider framework, implemented by ports and returned from CodenameOneImplementation.getDocumentProviderBridge() (null on unsupported ports, making the whole public API an inert no-op). | 
