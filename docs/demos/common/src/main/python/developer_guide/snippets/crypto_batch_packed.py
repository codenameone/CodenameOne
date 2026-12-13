# Python twin of crypto-batch-packed (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import CryptoBatch
from java.com.codename1.util import Simd


def snippet():
    # tag::crypto-batch-packed[]
    count = 1024
    simd = Simd.get()
    hashes = simd.allocByte(32 * count)
    signatures = simd.allocByte(64 * count)
    publicKeys = simd.allocByte(33 * count)
    results = simd.allocByte(count)
    # ... fill entry i at 32 * i, 64 * i and 33 * i ...
    CryptoBatch.verifySecp256k1(hashes, signatures, publicKeys, 33, results, count)
    # results[i] is 1 for a valid entry and 0 for any other
    # end::crypto-batch-packed[]
