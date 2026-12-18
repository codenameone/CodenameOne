# Python twin of io-java-178.
from java.com.codename1.components import ToastBar
from java.com.codename1.io.filechooser import FileDialogOption, FileDialogRequest, FileTypeFilter, SaveFileRequest
from java.com.codename1.ui import Display, Label, Slider
from java.com.codename1.ui.layouts import BoxLayout


def snippet():
    # tag::io-java-178[]
    formatPanel = BoxLayout.encloseY(Label("JPEG quality"), Slider())

    def writeReport(result, out):
        pdf = result.getSelectedFilterIndex() == 0
        all = "All" == result.getOptionValue("pages")
        # write the report to out as PDF or text
        pass

    def onSaved(result):
        if result.getError() is not None:
            ToastBar.showErrorMessage("Export failed")

    Display.getInstance().showSaveDialog(SaveFileRequest()
            .title("Export")
            .suggestedName("Report.pdf")
            .addFilter(FileTypeFilter("PDF document")
                    .extensions("pdf").mimeTypes("application/pdf").utTypes("com.adobe.pdf"))
            .addFilter(FileTypeFilter("Plain text")
                    .extensions("txt").mimeTypes("text/plain"))
            .addOption(FileDialogOption.choice("pages", "Pages", "All", "Current"))
            .accessory(formatPanel)
            .hint(FileDialogRequest.HINT_MAC_SHOWS_TAG_FIELD, True)
            .hint(FileDialogRequest.HINT_WIN_CLIENT_GUID, "6f1c2c7e-9a1b-4c55-8f2a-3e5d1b0a7c11")
            .content(writeReport),
        onSaved)
    # end::io-java-178[]
