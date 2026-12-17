# Python twin of security-java-040 (scripts/developer-guide/guide_languages.rb).
from java.com.codename1.security import PrivateKey, PublicKey


def snippet(x509SpkiBytes, pkcs8DerBytes):
    # tag::security-java-040[]
    pub  = PublicKey.rsa(x509SpkiBytes)          # openssl rsa -pubout -outform DER
    priv = PrivateKey.rsa(pkcs8DerBytes)         # openssl pkcs8 -topk8 -nocrypt -outform DER
    # end::security-java-040[]
