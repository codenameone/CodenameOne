# Python twin of crypto-batch (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import CryptoBatch


def snippet():
    # tag::crypto-batch[]
    # A block's deposits; filled from the transactions being scanned.
    hashes = []
    signatures = []
    publicKeys = []
    valid = CryptoBatch.verifySecp256k1(hashes, signatures, publicKeys)
    good = 0
    for v in valid:
        if v:
            good += 1
    # end::crypto-batch[]
