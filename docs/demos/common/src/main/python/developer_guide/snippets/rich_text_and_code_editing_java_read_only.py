# Python twin of rich-text-and-code-editing-java-read-only (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.ui import RichTextComponent
from java.com.codename1.ui.editor import TextStyle


def snippet(form):
    # tag::rich-text-and-code-editing-java-read-only[]
    view = RichTextComponent()

    # From Markdown, HTML, or any RichTextFormat:
    view.setMarkdown("# Trip summary\n\n"
                     + "Departs **09:40**, arrives *11:15*. See the [itinerary](app://itinerary) for details.\n\n"
                     + "- Window seat\n"
                     + "- Carry-on only")
    # view.setHtml("<h1>Trip summary</h1><p>Departs <b>09:40</b> ...</p>")
    # view.setContent(source, RichTextFormat.ASCIIDOC)

    # Or assembled run by run with editor TextStyle values:
    built = RichTextComponent()
    (built.append("Status: ", TextStyle.DEFAULT)
     .append("confirmed", TextStyle.DEFAULT.withBold(True).withForeColor(0x1a7f37)))

    form.add(view)
    # end::rich-text-and-code-editing-java-read-only[]
