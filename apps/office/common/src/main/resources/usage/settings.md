# Settings

One section per settings screen or option; `UsageDocs.settings()` lists them and the gate in
`UsageGuideTest` fails on a missing or filler entry.

## settings.appearance
The View menu's Light, Dark and Match System choices set the look of the whole application. Match System follows the operating system and changes with it; the choice is remembered between runs.

## settings.darkPage
Dark Page While Dark, in the View menu, shows the page, slide or drawing you edit with its colours inverted and hues kept, so a white page turns dark while red text stays red. It is off by default and has no effect on spreadsheets, whose grid already follows the theme.

## settings.zoom
Zoom In, Zoom Out and Fit Width in the View menu change how large the page is shown, without changing the document. The shortcuts are Command or Control with the plus, minus and zero keys.

## settings.assistant
Assistant Settings, in the Office menu, picks where the writing assistant runs. Nothing leaves the computer unless you choose a server; press Done to close the screen.

## settings.assistant.builtIn
The card for this computer's built-in model uses the model the operating system provides. It is private and free, and its quality depends on the operating system.

## settings.assistant.download
Download a model lists the models this installation offers, with their size and licence. Choosing one downloads it, showing the progress, and uses it once it is on the computer.

## settings.assistant.server
Use a server sends the assistant's requests to an OpenAI-compatible endpoint. Fill in its address, such as http://localhost:11434/v1, the model name and, only if the server asks for one, an API key, then press Use this server.

## settings.server
Server settings, which only administrators can open, configures the Office server you are signed in to. Values fixed by the server's configuration are listed and cannot be changed here.

## settings.server.name
Server name is the name the server shows to people signing in, such as Codename One Office. Press Save after changing it.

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
Turns on watermarking in the server's privacy settings. The switch is saved with the settings, but nothing in this version of the app adds a watermark yet.

## settings.privacy.minimalProfile
Asks for minimal student profiles in the server's privacy settings. The switch is saved with the settings, but nothing in this version of the app acts on it yet.

## settings.privacy.classOnlyNearby
Limits nearby classroom sharing for students to the members of their own class.

## settings.privacy.staffViewSubmissions
Records whether staff may view student submissions in the server's privacy settings. The switch is saved with the settings, but nothing in this version of the app enforces it yet.

## settings.privacy.dlp
Data loss prevention checks what is shared for sensitive content: off does nothing, warn asks before sending, and block refuses to send.

## settings.audit
The audit log, for administrators, lists who did what on the server. Filter it by user, by action such as dlp-warn or label, and by a from and to date such as 2026-01-31.
