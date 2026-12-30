# Python twin of code-editor-help.


def snippet(editor):
    # tag::code-editor-help[]
    def on_hover(ed, code, offset, result):
        on_round = code.startswith("round", code.rfind(" ", 0, offset + 1) + 1)
        result.onSucess("round(number, digits)\nRounds to a number of decimals." if on_round else None)

    def on_signature(ed, code, offset, argument, result):
        result.onSucess("round(NUMBER, digits)" if argument == 0 else "round(number, DIGITS)")

    editor.setHoverProvider(on_hover)
    editor.setSignatureHelpProvider(on_signature)
    # end::code-editor-help[]
