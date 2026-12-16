# Tasks

One section per task page; `UsageDocs.tasks()` lists them and the guide's index links each.

## task.trackChanges
Turn on Track changes on the Review tab before you edit; while it is on, every insertion and deletion is recorded under your author name, set in Tracking options. Use Next change and Previous change to step through the edits, Accept or Reject for the one at the caret, or Accept all and Reject all for every change at once. Changes lists them all with their authors, and Markup chooses how much of the markup the page shows.

## task.share
Save the file to a server, then choose Share in the File menu. The sharing dialog sets who can view or edit the file and creates links to it. A sensitivity label on the file, and your organization's privacy settings, can limit what the dialog allows; a student account may not be allowed public links.

## task.driveSession
With a file open from OneDrive, choose Share in the File menu and then Start encrypted session. The app creates a folder for the session on your drive and shows its join code; send the code to the people you invite, over any channel you like; type a colleague's address and choose Invite to share that folder with them through your drive. Edits are encrypted on each device before they reach the folder, so the drive stores only what it cannot read, and a device is let in only when you invited its owner. Remove takes a person's access to the folder away and then changes the key, so they cannot read anything written afterwards. Leave session stops exchanging edits; the folder stays on your drive.

To join a session someone invited you to, open the OneDrive file list, choose Join Encrypted Session in the File menu, type the join code and choose Join. The app waits until the owner's device lets yours in, then opens a new editor of the right kind with the session's document; your own files are never mixed into it. If you were removed from a session and invited again, join again with the same code: you start from the document as it is now and read everything written from then on, but you never get the key used while you were out, so the edits stored from that time stay unreadable to you.

After restarting the app, the person who started a session gets back into it from the same file: choose Share and then Rejoin your session. The app opens a new editor from the session's latest document, with the same people invited.

## task.connectDrive
Google Drive opens through Google Drive for desktop, the app Google makes for macOS and Windows. Once it is installed and signed in, your Drive folder is under Locations in the sidebar, and Word, Excel and PowerPoint files there open and save in place; Google Docs can still open and co-edit them. Choosing Google Drive before that walks you through installing it and notices the folder by itself. A Google Docs, Sheets or Slides file in that folder is in Google's own format and lives online: opening it explains that and opens it in your browser. To edit one here, download it from Google as a Word, Excel or PowerPoint file into the folder.

To open files in OneDrive, choose it under Locations in the sidebar, Connect OneDrive in the File menu, or OneDrive in Settings, Accounts. When your copy of the app comes with a registration, your browser opens the sign-in page at once; choose your account and allow access, and the app continues by itself. If you closed the browser, choose Open the browser again, or Start over.

When it has none, the app walks you through registering your own, which Microsoft requires of every app that opens your files: an app registration for personal and work accounts with a mobile and desktop redirect URI of http://localhost. Each step opens the right page of the console and lists the exact values to enter, with Copy buttons. Paste the client ID and choose Connect. The registration stays on this computer, and sign-in goes straight to the service with no server in between. If something goes wrong, the app says what happened and offers the step that fixes it; if the browser shows an error instead, the waiting screen lists the common ones with the step for each.

## task.saveToFolder
On OneDrive, Save a copy asks where to put the copy. Tap a folder to open it, Up to go back, or type a name and choose New folder to create one inside the folder you are in; Save here writes the copy there.

## task.macro
Open the script editor with Macros on the Tools tab to write, run and manage the scripts saved with the file. A script reaches the open file through the office object and can run any command by its id, which this guide shows on every command page. To start from what you do by hand, choose Record macro, run the commands, and choose it again to stop: the recording opens in the script editor to be named and saved with the file.

## task.submitAssignment
With the assignment's file open, choose Submit in the File menu to send it for review in the workflow it belongs to. The app tells you when the file is not part of a workflow, so a file you created yourself cannot be submitted this way.

## task.encrypt
Choose Encrypt in the File menu and set a password; from then on the file cannot be opened without it. Run the command again to remove the password. Nobody can recover a lost password, so keep it somewhere safe.

## task.joinGroup
On a server, choose Join a group in the File tab and type the invite code your teacher or group lead gave you. You join at once, or, when the code needs approval, your request waits until a lead approves it. File > Groups then lists the classes, departments and teams you belong to, with your role in each. In a classroom without a server, choose Join a classroom on the Tools tab, under Classroom, pick your teacher's device from the ones in range and type the code your teacher shows.
