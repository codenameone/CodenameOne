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
"""``ChainVectorTest``: the units, the addresses, the derivation and the
EIP-1559 signature the chain mode relies on, against published vectors.
Needs no node."""
import pytest

from java.com.codename1.crypto import UInt256
from java.com.codename1.crypto.evm import EvmAddress, EvmTransaction
from java.com.codename1.crypto.hd import Bip32
from java.com.codename1.security import Hash

from bastion.chain import chain

KEY = "4c0883a69102937d6231471b5dbb6204fe5129617082792ae468d01a3f362318"
SEED = "5eb00bbddcf069084889a8ab9155568165f5c453ccb85e70811aaed6f6da5fc1" \
       "9a5ac40b389cd370d086206dec8aa6c43daea6690f20ad3d8d48b2d2ce9e38e4"


def hex_of(b):
    return str(Hash.toHex(b))


def test_wei_and_gwei_convert_exactly_and_round_down():
    assert hex_of(chain.from_gwei(1500000000).toMinimalBytes()) == "14d1120d7b160000"
    assert chain.gwei(chain.from_gwei(1500000000)) == 1500000000
    dusty = UInt256.parse("0x14d1120d7b160001")
    assert chain.gwei(dusty) == 1500000000
    assert chain.ceil_gwei(dusty) == 1500000001
    assert str(UInt256.valueOf(0).toQuantity()) == "0x0"
    assert str(UInt256.valueOf(1337).toQuantity()) == "0x539"
    assert UInt256.parse("0x539").longValueExact() == 1337
    with pytest.raises(Exception):
        chain.gwei(UInt256.parse("0xffffffffffffffffffffffffffffffffffffffff"))


def test_addresses_follow_eip55():
    for a in ("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359",
              "0xdbF03B407c01E7cD3CBea99509d93f8DDDC8C6FB", "0xD1220A0cf47c7B9Be7A2E6BA89F429762e7b9aDb"):
        assert str(EvmAddress.parse(a.lower()).toChecksumString()) == a
        assert EvmAddress.isValid(a)
    # One character's case flipped: the checksum catches it.
    assert not EvmAddress.isValid("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAeD")
    # No checksum at all is accepted, as wallets do.
    assert EvmAddress.isValid("0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed")
    assert not EvmAddress.isValid("0x5aaeb6053f3e94c9b9a09f33669435e7ef1beae")
    assert not EvmAddress.isValid("5aaeb6053f3e94c9b9a09f33669435e7ef1beaed00")
    assert not EvmAddress.isValid("0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaeg")


def test_a_key_has_its_known_address():
    assert str(EvmAddress.fromPrivateKey(Hash.fromHex(KEY)).toLowerCaseString()) \
        == "0x2c7536e3605d9c16a7a3d7b1898e529396a65c23"


def test_an_eip1559_transfer_signs_to_the_known_bytes():
    tx = EvmTransaction.eip1559(1337, 3, chain.from_gwei(2), chain.from_gwei(100), 21000,
                                EvmAddress.parse("0x3535353535353535353535353535353535353535"),
                                chain.from_gwei(1500000000), None)
    assert hex_of(tx.signingHash()) == "0b1bd411c9eb4da68dee78e282b1a66831167368952179f857f69a680f642cba"
    signed = tx.sign(Hash.fromHex(KEY))
    assert hex_of(signed.encode()) == (
        "02f87582053903847735940085174876e8008252089435353535353535353535353535353535"
        "353535358814d1120d7b16000080c001a0c34cfde89d316325c60fc29e10403b382c28543668c155"
        "2957112c5496125a30a0453e3bcbf326db30b59ea3015c8faf5c190800bddf6f53c83d1967df5c06"
        "4dbc")
    assert hex_of(signed.hash()) == "f0a0c01af56fcf57face413edf956894ebd29855b1143abde08823d6b4827b8e"
    # The signature names its signer: what a node checks.
    assert signed.sender().equals(EvmAddress.fromPrivateKey(Hash.fromHex(KEY)))


def test_deposit_and_hot_keys_derive_as_standard_wallets_do():
    seed = Hash.fromHex(SEED)
    first = Bip32.master(seed).derive("m/44'/60'/0'/0/0")
    assert hex_of(first.privateKey()) == "1ab42cc412b618bdea3a599e3c9bae199ebf030895b039e9db1e30dafb12b727"
    assert str(EvmAddress.fromPublicKey(first.publicKey()).toLowerCaseString()) \
        == "0x9858effd232b4033e47d90003d41ec34ecaeda94"
    signer = chain.SeedSigner(seed)
    assert signer.deposit_address(7) == "0x593814d3309e2df31d112824f0bb5aa7cb0d7d47"
    assert signer.hot_address() == "0x78839f6054d7ed13918bae0473ba31b1ca9d7265"
    # What the signer hands a transaction verifies as the hot wallet's.
    tx = EvmTransaction.eip1559(1337, 0, chain.from_gwei(1), chain.from_gwei(3), 21000,
                                EvmAddress.parse(signer.deposit_address(7)), chain.from_gwei(5), None)
    signed = tx.withSignature(signer.sign_with_hot(tx.signingHash()))
    assert str(signed.sender().toLowerCaseString()) == signer.hot_address()
    signed = tx.withSignature(signer.sign_with_deposit(7, tx.signingHash()))
    assert str(signed.sender().toLowerCaseString()) == signer.deposit_address(7)


def test_a_transaction_refuses_bad_fields():
    to = EvmAddress.parse("0x3535353535353535353535353535353535353535")
    with pytest.raises(Exception):
        EvmTransaction.eip1559(0, 0, UInt256.ZERO, UInt256.ZERO, 21000, to, UInt256.ZERO, None)
    with pytest.raises(Exception):
        EvmAddress.parse("0x35")
    tx = EvmTransaction.eip1559(1, 0, UInt256.ZERO, UInt256.ZERO, 21000, to, UInt256.ZERO, None)
    bad = bytearray(65)
    bad[64] = 2
    with pytest.raises(Exception):
        tx.withSignature(bytes(bad))
    with pytest.raises(ValueError):
        chain._checked("http://node.example:8545")
