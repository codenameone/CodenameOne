# Python twin of vault-handle (scripts/developer-guide/python_twins.rb).


def snippet(vault, payload, storeInCache):
    # tag::vault-handle[]
    def onKey(key):
        # There is no getEncoded() on a KeyHandle, and no method that adds one.
        key.seal(payload, None).ready(lambda sealed: storeInCache(sealed))

    vault.operationalKey("cache").ready(onKey)
    # end::vault-handle[]
