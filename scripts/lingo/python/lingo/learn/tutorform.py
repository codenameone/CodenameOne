"""Where the AI tutor runs, and the choice to download one.

The phone's own model is used whenever it has one. A phone without one can
download a small open model -- 470 MB, once -- and run it on the device; the
download asks first, and waits for Wi-Fi unless the learner says otherwise.
The cloud tutor is a separate, explicit opt-in."""
from java.com.codename1.components import InfiniteProgress
from java.com.codename1.ui import Container, Dialog, FontImage, Label
from java.com.codename1.ui.layouts import BorderLayout, BoxLayout

from lingo import prefs
from lingo.ai import tutors
from lingo.ui import lang, ui


def show(previous):
    f = ui.form(lang.tr("AI tutor"), "Tutor")
    f.setUIID("LnCanvas")
    f.getContentPane().setUIID("LnCanvas")
    ui.back(f, previous)
    page = Container(BoxLayout.y())
    page.setScrollableY(True)
    page.setUIID("LnCanvas")
    page.setName("tutor")
    kind = tutors.engine().kind()
    now = Container(BorderLayout())
    now.setUIID("LnHeroCard")
    words = Container(BoxLayout.y())
    words.add(Label(lang.tr("YOUR TUTOR"), "LnHeroKicker"))
    words.add(Label(lang.tr(tutors.describe(kind)), "LnDashTitle"))
    words.add(ui.text(lang.tr(_explain(kind)), "LnDashText"))
    now.add(BorderLayout.CENTER, words)
    page.add(now)
    found = Container(BoxLayout.y())
    found.setUIID("LnBlock")
    if tutors.downloading():
        found.add(ui.row(FontImage.MATERIAL_DOWNLOADING, lang.tr("Downloading the offline tutor"),
                         lang.tr("You can keep practising. It is ready in a few minutes."), InfiniteProgress()))
    elif tutors.canDownload():
        row = ui.row(FontImage.MATERIAL_DOWNLOAD_FOR_OFFLINE, lang.tr("Download the offline tutor"),
                     lang.tr("Qwen2.5 0.5B, 470 MB. Runs privately on this phone."), None)
        ui.tap(row, "download-model", lambda e: _download(previous))
        found.add(row)
    elif kind == tutors.LOCAL:
        row = ui.row(FontImage.MATERIAL_DELETE, lang.tr("Remove the offline tutor"),
                     lang.tr("Frees 470 MB. You can download it again."), None)

        def remove(e):
            tutors.forgetModel()
            show(previous)

        ui.tap(row, "remove-model", remove)
        found.add(row)
    found.add(ui.row(FontImage.MATERIAL_WIFI, lang.tr("Download on Wi-Fi only"), None,
                     ui.toggle("wifi-only", prefs.wifiOnlyModel(), prefs.setWifiOnlyModel)))

    def cloud(on):
        prefs.setCloudTutor(on)
        show(previous)

    found.add(ui.row(FontImage.MATERIAL_CLOUD, lang.tr("Use the cloud tutor"),
                     lang.tr("When this phone has no model. What you say is sent to Lingo's AI provider."),
                     ui.toggle("cloud-tutor", prefs.cloudTutor(), cloud)))
    page.add(found)
    page.add(ui.text(lang.tr("Speech recognition and the voice always run on the phone."), "LnScreenText"))
    f.add(BorderLayout.CENTER, page)
    f.show()


def _explain(kind):
    if kind == tutors.SYSTEM:
        return "Your phone's built-in AI answers. Nothing you say leaves the device."
    if kind == tutors.LOCAL:
        return "The model you downloaded answers, on this phone. Works offline."
    if kind == tutors.CLOUD:
        return "A cloud model answers through Lingo's server."
    return ("A scripted partner keeps conversations going. Download the offline tutor or turn on the cloud "
            "tutor for free conversation.")


def _download(previous):
    if prefs.wifiOnlyModel() and not tutors.onWifiOrUnknown():
        ui.say(lang.tr("Connect to Wi-Fi to download, or turn off Wi-Fi only."))
        return
    if not Dialog.show(lang.tr("Download 470 MB?"),
                       lang.tr("The tutor model is downloaded once and stays on this phone."),
                       lang.tr("Download"), lang.tr("Not now")):
        return
    tutors.download(lambda ok: ui.say(lang.tr("The offline tutor is ready") if ok
                                      else lang.tr("The download failed. Try again later.")))
    show(previous)
