# Python twin of restore-credentials-lifecycle.
from java.com.codename1.io.rest import Rest
from java.com.codename1.io.webauthn import RestoreCredentials
from java.com.codename1.system import Lifecycle
from java.com.codename1.ui import Button, Form, Label
from java.com.codename1.ui.layouts import BoxLayout

SERVER = "https://api.example.com"


def snippet():
    # tag::restore-credentials-lifecycle[]
    class NotesApp(Lifecycle):
        def init(self, context):
            super().init(context)
            # Once, before anything signs in or restores.
            RestoreCredentials.setServer(RestoreCredentials.backend("https://api.example.com"))

        def runApp(self):
            # start() must not wait, so show something neutral first.
            loading = Form("Notes", BoxLayout.y())
            loading.add(Label("Loading..."))
            loading.show()

        def onReady(self, firstLaunch):
            if not firstLaunch:
                return
            # Blocking is allowed in onReady. A local flag would not do here:
            # Android's backup copies it to the new device.
            if Rest.get(SERVER + "/api/me").getAsJsonMap().getResponseCode() == 200:
                # Already signed in, perhaps from before this version: make
                # sure this installation has a key. A no-op once it has one.
                RestoreCredentials.signedIn()
                self.showNotes()
                return

            # A new device: sign the user in from the old device's restore key.
            # restore() answers False, never an error, when it cannot.
            def restored(ok):
                if ok:
                    self.showNotes()
                else:
                    self.showSignIn()
            RestoreCredentials.restore().ready(restored)

        def showSignIn(self):
            f = Form("Sign in", BoxLayout.y())
            signIn = Button("Sign in")

            def signed(e):
                # ... your own sign-in, and when it succeeds:
                RestoreCredentials.signedIn()
                self.showNotes()
            signIn.addActionListener(signed)
            f.add(signIn)
            f.show()

        def endServerSession(self):
            # Your own sign-out request goes here, with whatever your server
            # asks of it (a Codename One backend wants its CSRF token).
            pass

        def showNotes(self):
            f = Form("Notes", BoxLayout.y())
            signOut = Button("Sign out")

            def settled(done, error):
                self.endServerSession()
                self.showSignIn()
            # Revoking the key needs the session, so end the session only
            # once signedOut() has settled, whatever its outcome.
            signOut.addActionListener(lambda e: RestoreCredentials.signedOut().onResult(settled))
            f.add(signOut)
            f.show()

    # end::restore-credentials-lifecycle[]
    return NotesApp
