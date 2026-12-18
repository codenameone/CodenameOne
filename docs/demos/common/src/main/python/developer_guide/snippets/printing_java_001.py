# Python twin of printing-java-001 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.components import ToastBar
from java.com.codename1.printing import Printer


def snippet(renderChart):
    # tag::printing-java-001[]
    chart = renderChart()  # your own drawing code

    def on_printed(result):
        if result.isFailed():
            ToastBar.showErrorMessage("Print failed: " + str(result.getError()))

    Printer.printImage(chart, on_printed)
    # end::printing-java-001[]
