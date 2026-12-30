# Python twin of code-editor-help.


def snippet(editor):
    # tag::code-editor-help[]
    def name_from(code, end):
        start = end
        while start > 0 and code[start - 1].isalnum():
            start -= 1
        return start

    def on_hover(ed, code, offset, result):
        end = offset
        while end < len(code) and code[end].isalnum():
            end += 1
        on_round = code[name_from(code, offset):end] == "round"
        result.onSucess("round(number, digits)\nRounds to a number of decimals." if on_round else None)

    def on_signature(ed, code, offset, argument, result):
        # The parenthesis the caret is inside, past the calls that already closed.
        at = offset - 1
        closed = 0
        while at > 0 and (code[at] != "(" or closed > 0):
            closed += 1 if code[at] == ")" else -1 if code[at] == "(" else 0
            at -= 1
        if at <= 0 or code[name_from(code, at):at] != "round":
            result.onSucess(None)
        else:
            result.onSucess("round(NUMBER, digits)" if argument == 0 else "round(number, DIGITS)")

    editor.setHoverProvider(on_hover)
    editor.setSignatureHelpProvider(on_signature)
    # end::code-editor-help[]
