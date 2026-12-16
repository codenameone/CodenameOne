# com.codename1.xml

Public API in `com.codename1.xml` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

CharEntities |  | com.codename1.xml.CharEntities | The character entity tables of the XML and HTML parsers, and the lookups over them. | 
com.codename1.xml |  | com.codename1.xml | The XML package allows parsing XML documents into DOM objects. | 
Element |  | com.codename1.xml.Element | The Element class defines a single XML element with its attributes and children. | 
ParserCallback |  | com.codename1.xml.ParserCallback | A callback used to dispatch errors encountered while parsing XML resources | 
XMLParseException |  | com.codename1.xml.XMLParseException | Thrown by an XMLParser refusing malformed input (see XMLParser#setRejectMalformed(boolean)) when the document is not well formed, nests deeper than XMLParser#setMaxDepth(int), or references an entity the parser does n... | 
XMLParser | XML parse, DOM parser, SAX, XmlPullParser, NSXMLParser | com.codename1.xml.XMLParser | Parser class used to parse an XML document into a DOM object (Element). | 
XMLWriter |  | com.codename1.xml.XMLWriter | XMLWriter writes an XML com.codename1.xml.Element into an XML string/file this allowing us to serialize previously parsed and modified XML. | 
