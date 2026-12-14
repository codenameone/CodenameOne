# Copyright (c) 2026, Codename One and/or its affiliates.
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to
# deal in the Software without restriction, including without limitation the
# rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
# sell copies of the Software, and to permit persons to whom the Software is
# furnished to do so.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
# FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
# IN THE SOFTWARE.
#
"""``Chain``: real ETH custody on an EVM node, switched on by
``bastion.chain.rpc-url``.

With no node configured -- every profile this sample ships, and the
tests -- ETH moves only inside the ledger, as the Java server does then:
``handles`` is false, a withdrawal posts to ``SYS_CHAIN``, the deposit
address says it is not live and the custody report is empty.
"""
from sqlalchemy import select

from bastion import config
from bastion.domain import ChainTransfer

ASSET = "ETH"


def enabled():
    return len((config.get("bastion.chain.rpc-url") or "").strip()) > 0


def check_configuration():
    """The node half is not ported: a server told to use one refuses to
    start rather than silently keeping coins inside the ledger."""
    if enabled():
        raise RuntimeError("bastion.chain.rpc-url is set, and the Python server does not drive an EVM node:"
                           " run the Java server for on-chain custody")


def handles(asset):
    return enabled() and asset == ASSET


def chain_id():
    return int(str(config.get("bastion.chain.id")).strip())


def custody_report(s):
    """``CustodyDto``."""
    return {"live": False, "asset": ASSET, "chainId": 0, "hotWallet": "", "hotBalance": 0, "onChain": 0,
            "owed": 0, "inTransit": 0}


def queue(s, entry_id, owner, to, gwei):
    check_configuration()


def history(s, owner):
    return list(s.scalars(select(ChainTransfer).where(ChainTransfer.owner == owner)
                          .order_by(ChainTransfer.created_at.desc())))


def transfer_dto(t):
    """``ChainTransferDto``."""
    return {"id": t.id, "direction": t.direction, "asset": t.asset, "address": t.address, "amount": t.amount,
            "status": t.status, "txHash": t.tx_hash if t.tx_hash.startswith("0x") else "",
            "blockNumber": t.block_number, "fee": t.fee, "detail": t.detail, "createdAt": t.created_at}
