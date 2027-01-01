# Python twin of code-editor-help.


def snippet(editor):
    # tag::code-editor-help[]
    def name_from(code, end):
        start = end
        while start > 0 and (code[start - 1].isalnum() or code[start - 1] == "_"):
            start -= 1
        return start

    def on_hover(ed, code, offset, result):
        end = offset
        while end < len(code) and (code[end].isalnum() or code[end] == "_"):
            end += 1
        on_round = code[name_from(code, offset):end] == "round"
        result.onSucess("round(number, digits)\nRounds to a number of decimals." if on_round else None)

    def on_signature(ed, code, offset, argument, result):
        # The names before the parentheses still open at the caret, "" for one that only groups.
        calls = []
        quoted = False
        for at in range(code.rfind("\n", 0, offset) + 1, offset):
            if code[at] == '"':
                quoted = not quoted
            elif not quoted and code[at] == "(":
                name_end = len(code[:at].rstrip(" "))
                calls.append(code[name_from(code, name_end):name_end])
            elif not quoted and code[at] == ")" and calls:
                calls.pop()
        while calls and not calls[-1]:
            calls.pop()
        if not calls or calls[-1] != "round":
            result.onSucess(None)
        else:
            result.onSucess("round(NUMBER, digits)" if argument == 0 else "round(number, DIGITS)")

    editor.setHoverProvider(on_hover)
    editor.setSignatureHelpProvider(on_signature)
    # end::code-editor-help[]
