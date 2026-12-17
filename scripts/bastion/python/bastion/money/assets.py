"""The assets the bank holds, as the server lists them: their codes, names
and how many decimal places a unit has. Fiat first, then crypto."""
from bastion.net import api, net

FIAT = "FIAT"
CRYPTO = "CRYPTO"
REPORTING = "USD"


class Asset:
    def __init__(self, code, name, kind, decimals):
        self.code = code
        self.name = name
        self.kind = kind
        self.decimals = decimals

    def isCrypto(self):
        return self.kind == CRYPTO


_all = []
_loaded = False


def load(then):
    if _loaded:
        then()
        return

    def got(lst):
        replace(lst)
        then()

    api.banking().assets(net.to(got, lambda status, message: then()))


def replace(lst):
    global _all, _loaded
    out = []
    for crypto in (False, True):
        for dto in lst:
            if (dto.kind() == CRYPTO) == crypto:
                out.append(Asset(dto.code(), dto.name(), dto.kind(), dto.decimals()))
    _all = out
    _loaded = True


def get(code):
    for asset in _all:
        if asset.code == code:
            return asset
    return None


def decimals(code):
    asset = get(code)
    return 0 if asset is None else asset.decimals


def isCrypto(code):
    asset = get(code)
    return asset is not None and asset.isCrypto()


def everything():
    """Every asset, fiat first."""
    return list(_all)
