# com.codename1.mail

Public API in `com.codename1.mail` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Address |  | com.codename1.mail.Address | One mailbox: an optional display name and the address itself. | 
com.codename1.mail |  | com.codename1.mail | Email, shared by the device and the server: MimeWriter and MimeParser for the message format, Address for RFC 5322 addresses, HtmlText for the plain text alternative of an HTML body, and MailServerSettings for the ser... | 
com.codename1.mail.smtp |  | com.codename1.mail.smtp | Sending mail over SMTP: SmtpConnection speaks RFC 5321 with STARTTLS or implicit TLS, pipelining, SMTPUTF8 and the PLAIN, LOGIN and XOAUTH2 sign-in mechanisms. | 
com.codename1.mail.store |  | com.codename1.mail.store | Receiving mail: ImapStore and Pop3Store, the two com.codename1.mail.MailReceiver implementations. | 
FetchedMail |  | com.codename1.mail.FetchedMail | A message a MailReceiver fetched: its uid, which MailReceiver#markSeen and MailReceiver#delete take, and the parsed message. | 
HtmlText |  | com.codename1.mail.HtmlText | Derives the plain text alternative of an HTML body. | 
ImapStore |  | com.codename1.mail.store.ImapStore | An IMAP4rev1 mailbox (RFC 3501), for a mail client on a device and for a server reading an inbox. | 
MailAuthenticationException |  | com.codename1.mail.MailAuthenticationException | The mail server refused the credentials it was given, or offers no way to present them that is safe to use. | 
MailboxStatus |  | com.codename1.mail.store.MailboxStatus | What opening a mailbox reported: how many messages it holds and the values a local cache keys on. | 
MailException |  | com.codename1.mail.MailException | A mail that could not be sent: the server could not be reached, refused the sender, or refused the message. | 
MailFolder |  | com.codename1.mail.store.MailFolder | A mailbox an IMAP server listed: its name, the hierarchy delimiter and the attributes the server gave it. | 
MailReceiver |  | com.codename1.mail.MailReceiver | A mailbox read over POP3 or IMAP: MailReceivers#fromConfig opens one. | 
MailSendException |  | com.codename1.mail.MailSendException | A mail the server refused, with the reply it gave. | 
MailServerSettings |  | com.codename1.mail.MailServerSettings | Where and how to reach a mail server: host, port, encryption, timeouts and credentials. | 
MailTransport |  | com.codename1.mail.MailTransport | One way of handing an encoded mail to something that will deliver it: an SMTP server, a provider's API. | 
MemoryTransport |  | com.codename1.mail.MemoryTransport | Sends nothing: the transport of a server with no cn1.mail.url, and of every test. | 
MessageSummary |  | com.codename1.mail.store.MessageSummary | A message as a mailbox list shows it: uid, flags, size and the headers, with no body. | 
MimeMessage |  | com.codename1.mail.MimeMessage | The content of an outgoing mail, ready for MimeWriter: sender, recipients, subject, text and HTML bodies, attachments and inline images. | 
MimeParser |  | com.codename1.mail.MimeParser | Reads a received mail: an RFC 5322 message with MIME parts. | 
MimePart |  | com.codename1.mail.MimePart | A file inside a mail: an attachment, or an image the HTML shows inline. | 
MimeWriter |  | com.codename1.mail.MimeWriter | Writes a MimeMessage as the bytes a mail server takes: RFC 5322 headers and a MIME body. | 
Pop3Store |  | com.codename1.mail.store.Pop3Store | A POP3 mailbox (RFC 1939), with STLS (RFC 2595) and UIDL. | 
ReceivedMessage |  | com.codename1.mail.ReceivedMessage | A mail as MimeParser read it: the decoded headers, the text and HTML bodies and the attachments. | 
SmtpConnection |  | com.codename1.mail.smtp.SmtpConnection | One session with an SMTP server: RFC 5321 with the extensions a mail provider expects of a client today. | 
SocketConnector |  | com.codename1.mail.SocketConnector | The device's StreamConnector: a com.codename1.io.Socket, encrypted with the platform's own certificate checks. | 
StreamConnector |  | com.codename1.mail.StreamConnector | Opens the plain TCP connection a mail protocol runs over. | 
