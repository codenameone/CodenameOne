"""The person's name and the line about them that their contacts see."""
from java.com.codename1.ui.layouts import BorderLayout

from parley.net import account, session
from parley.ui import ui


def show(previous, saved):
    form = ui.form("Profile", "Profile")
    ui.back(form, previous)
    user = session.user()
    profile = account.profile()
    page = ui.page()
    ui.section(page, "About you")
    name = ui.field(page, "Name", "name", "What your contacts will see")
    name.setText(user.displayName() if profile is None else profile.name())
    about = ui.field(page, "About", "about", "Available")
    if profile is None:
        about.setText(user.about() or "")
    else:
        about.setText(profile.about() or "")
    error = ui.text("", "PlError")
    error.setName("error")
    save = ui.primary("Save", "submit", None)

    def submit(e):
        save.setEnabled(False)
        error.setText("")

        def failed(status, message):
            save.setEnabled(True)
            error.setText(message)
            ui.refresh(form)

        account.saveProfile(name.getText().strip(), about.getText().strip(), saved, failed)

    save.addActionListener(submit)
    page.add(error).add(save)
    page.add(ui.text("Your name and photo are seen by the people you talk to. Who sees your photo and when "
                     "you were last online is up to you, in Privacy.", "PlMuted"))
    form.add(BorderLayout.CENTER, page)
    form.show()
