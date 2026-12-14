# Settings

One section per settings screen or option; `UsageDocs.settings()` lists them and the gate in
`UsageGuideTest` fails on a missing or filler entry.

## settings.window
Settings, in the Quantum Office menu (Command and comma on a Mac), opens one window with every choice the app remembers, in sections: General (what File, New makes, how many recent files to list, saving automatically, the default app), Appearance, Editing (capitalizing sentences and the presenter display), Accounts (cloud and server accounts), AI (the assistant's model and cloud search) and Advanced (restoring the defaults). The search field filters every section at once.

## settings.appearance
Appearance, in Settings, chooses Light, Dark or Automatic for the whole application. Automatic follows the operating system and changes with it; the choice is remembered between runs.

## settings.darkPage
Dark Page While Dark, in the View menu and in Settings, Appearance, shows the page, slide or drawing you edit with its colours inverted and hues kept, so a white page turns dark while red text stays red. It is off by default and has no effect on spreadsheets, whose grid already follows the theme.

## settings.zoom
Every editor has the same zoom: the percentage at the right of the status bar opens 50%, 75%, 100%, 125%, 150%, 200% and Fit, and the View menu has Actual Size (Command or Control and zero), Zoom In, Zoom Out, Zoom to Fit (Command or Control and nine) and the same percentages. Only the content grows: a spreadsheet's headers and sheet tabs with it, the toolbar, inspector and status bar never.

## settings.assistant
Model and endpoint, in Settings, AI, picks where the writing assistant runs. Nothing leaves the computer unless you choose a server; press Done to close the screen.

## settings.assistant.builtIn
The card for this computer's built-in model uses the model the operating system provides. It is private and free, and its quality depends on the operating system.

## settings.assistant.download
Download a model lists the models this installation offers, with their size and licence. Choosing one downloads it, showing the progress, and uses it once it is on the computer.

## settings.assistant.server
Use a server sends the assistant's requests to an OpenAI-compatible endpoint. Fill in its address, such as http://localhost:11434/v1, the model name and, only if the server asks for one, an API key, then press Use this server.

## settings.server
Server settings, which only administrators can open, configures the Office server you are signed in to. Values fixed by the server's configuration are listed and cannot be changed here.

## settings.server.name
Server name is the name the server shows to people signing in, such as Quantum Office. Press Save after changing it.

## settings.server.registration
Registration decides who can create an account: open lets anyone sign up, invite needs an invitation, and closed stops new accounts.

## settings.server.providers
Sign-in providers lists, comma separated, which configured identity providers the sign-in screen offers. Leave it empty to offer every configured provider.

## settings.server.storage
Storage directory is the folder on the server where uploaded files are kept, such as data/blobs.

## settings.server.address
Public address is the address people reach the server at, such as https://office.example.com. Changing it signs everyone out.

## settings.server.secrets
Secrets holds the LTI file links secret and the SCIM token. Rotate makes a new random value, after asking, and stops everything signed with the old one at once; Set takes a value of at least 16 characters. A new value is shown once, so copy it then.

## settings.server.lti
LTI platforms lists the learning systems connected to the server, each with a Remove button. To add one, fill in its issuer, client id, token URL and JWKS URL and press Add platform.

## settings.privacy
The Privacy section of the server settings starts from a preset and holds switches for what students may do, and data loss prevention. The student limits apply to accounts in the student group, across the whole server.

## settings.privacy.studentPublicLinks
Lets students create public links to their files. Off, the app refuses a public link for a student account.

## settings.privacy.studentExport
Lets students download and export files. Off, the app refuses export for a student account.

## settings.privacy.studentPrint
Lets students print files. Off, the app refuses printing for a student account.

## settings.privacy.watermark
Turns on export watermarks in the server's privacy settings. With it on, every export, download and print of a Confidential server document is stamped with the label, who exported it and when: a text document carries the stamp as its page watermark in the exported copy (the open document is unchanged), and the server's export check returns the same stamp and records it in the audit log. Spreadsheets, presentations and drawings have no page watermark and are exported unstamped.

## settings.privacy.minimalProfile
Asks for minimal student profiles in the server's privacy settings. With it on, a student looking at the share list of a document they do not own sees other students' names replaced by a hidden placeholder; staff, the document's owner and the student themself still see every name. The server applies this before the list leaves it.

## settings.privacy.classOnlyNearby
Limits nearby classroom sharing for students to the members of their own class.

## settings.privacy.staffViewSubmissions
Lets group leads view their groups' submissions in the server's privacy settings. Every submission is recorded on the server, whatever its target (an email address, a webhook or an LTI course), and the submitter always sees their own in the Submissions screen. With this on, a lead also sees the submissions of the groups they lead, never another group's; with it off, only administrators do. Students never see another person's submission, a Restricted document is listed without its file name, and every view and refused view is in the audit log.

## settings.privacy.dlp
Data loss prevention checks what is shared for sensitive content: off does nothing, warn asks before sending, and block refuses to send.

## settings.audit
The audit log, for administrators, lists who did what on the server. Filter it by user, by action such as dlp-warn or label, and by a from and to date such as 2026-01-31.

## settings.defaultApp
Default App, in the Office menu on a desktop, lists every format the app edits, such as Word, Excel, PowerPoint, OpenDocument, Markdown and plain text, with the app that opens each today. Make Default for All asks the operating system to open the rest here; macOS may ask you to confirm each one. On the first launch the same offer appears once, and Don't Ask Again stops it without affecting this screen.
