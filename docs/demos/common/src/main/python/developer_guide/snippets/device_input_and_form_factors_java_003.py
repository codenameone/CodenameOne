# Python twin of device-input-and-form-factors-java-003 (scripts/developer-guide/guide_languages.rb).


def snippet(label, showMyContextMenu):
    # tag::device-input-and-form-factors-java-003[]
    def on_context_menu(e):
        e.consume()  # suppress the normal click/long-press handling
        showMyContextMenu(e.getX(), e.getY())
    label.addContextMenuListener(on_context_menu)
    # end::device-input-and-form-factors-java-003[]
