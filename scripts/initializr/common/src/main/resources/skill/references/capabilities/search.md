# com.codename1.search

Public API in `com.codename1.search` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

com.codename1.search |  | com.codename1.search | Private, on-device full text search. | 
SearchDocument |  | com.codename1.search.SearchDocument | A document as a SearchIndex sees it: an id, a title and the passages its text was split into. | 
SearchHit |  | com.codename1.search.SearchHit | One result of SearchIndex#search(String, int): the document, the passage that matched best, and a snippet of it with the matched words marked. | 
SearchIndex |  | com.codename1.search.SearchIndex | A private full text index kept on the device: an incremental inverted index over SearchDocument passages, ranked with BM25, persisted encrypted with AES-GCM. | 
TextAnalyzer |  | com.codename1.search.TextAnalyzer | Turns text into the terms a search index stores, without regular expressions or the locale sensitive toLowerCase(). | 
