# com.codename1.security

Public API in `com.codename1.security` and its subpackages.

`name | also known as | where (import / goal / tool / MCP server) | what it does | see`

Aes | AES, encrypt, decrypt, symmetric encryption, javax.crypto Cipher | com.codename1.security.Aes | AES (FIPS 197) in CBC mode over whole 16 byte blocks, with no padding: the building block of formats that define their own padding or key handling, such as the PDF security handler. | 
AppShield | certificate pinning, SSL pinning, tamper detection, app protection, RASP | com.codename1.security.shield.AppShield | API shielding: proves to your own backend that a request came from a genuine, unmodified build of your app running on a device that has not been tampered with. | 
Argon2 |  | com.codename1.security.Argon2 | Argon2id password hashing (RFC 9106, version 0x13), computed on one thread whatever the lane count; the lanes change the result, not the speed. | 
AssociatedData |  | com.codename1.security.vault.AssociatedData | The context an envelope is bound to, serialized to bytes exactly one way. | 
AuthenticationOptions |  | com.codename1.security.AuthenticationOptions | Configures a single call to Biometrics#authenticate(AuthenticationOptions). | 
Base32 |  | com.codename1.security.Base32 | Base32 encoder/decoder per RFC 4648. | 
BiometricError |  | com.codename1.security.BiometricError | Typed error codes returned by Biometrics and SecureStorage when an asynchronous operation fails. | 
BiometricException |  | com.codename1.security.BiometricException | Thrown via the failure path of an AsyncResource returned by Biometrics or SecureStorage when the underlying biometric or keychain operation fails. | 
BiometricPromptType |  | com.codename1.security.BiometricPromptType | What an application should call the device's biometric authentication in its own UI -- the wording and icon of a "sign in with ..." button. | 
Biometrics | fingerprint, Face ID, Touch ID, BiometricPrompt, LocalAuthentication, local_auth, biometric login | com.codename1.security.Biometrics | Entry point for biometric authentication (Touch ID, Face ID, fingerprint, Android BiometricPrompt). | 
BiometricType |  | com.codename1.security.BiometricType | Enumerates the biometric authentication modalities that may be available on a device. | 
Blake2b |  | com.codename1.security.Blake2b | BLAKE2b (RFC 7693), with an optional key and any digest length from 1 to 64 bytes. | 
CertificateRequest |  | com.codename1.security.CertificateRequest | A PKCS#10 certificate signing request (RFC 2986): what a device sends a certificate authority to get the client certificate it then presents over mutual TLS. | 
Cipher |  | com.codename1.security.Cipher | Convenience entry points for symmetric (AES) and asymmetric (RSA) encryption. | 
com.codename1.security |  | com.codename1.security | Cryptographic primitives and conveniences: hashing, message authentication, symmetric/asymmetric encryption, digital signatures, JWTs, OTPs and random number generation. | 
com.codename1.security.hardening |  | com.codename1.security.hardening | Read-only reporting of Codename One App Hardening status for the current build. | 
com.codename1.security.shield |  | com.codename1.security.shield | API shielding: attestation tokens, over-the-air certificate pinning, and runtime self-protection reporting. | 
com.codename1.security.shield.spi |  | com.codename1.security.shield.spi | Service-provider interface between the public shield API and the attestation engine. | 
com.codename1.security.vault |  | com.codename1.security.vault | Password-protected storage that works the same way on Android, iOS and in a browser, and that says what it does and does not protect. | 
com.codename1.security.vault.spi |  | com.codename1.security.vault.spi | The single extension point a port implements to take part in com.codename1.security.vault.Vault. | 
CryptoBatch |  | com.codename1.security.CryptoBatch | Many signature verifications or hashes in one call: the deposits of a block an exchange scans, the transactions an indexer checks, the leaves of a Merkle tree. | 
CryptoEngine |  | com.codename1.security.CryptoEngine | The seam through which a platform supplies faster implementations of the compute-heavy cryptography in this package. | 
CryptoException |  | com.codename1.security.CryptoException | Thrown by classes in this package when a cryptographic operation fails. | 
DeviceIntegrity | root detection, jailbreak detection, Play Integrity, App Attest, SafetyNet | com.codename1.security.DeviceIntegrity | Device-integrity and runtime self-protection (RASP) entry point. | 
DeviceProtection |  | com.codename1.security.vault.spi.DeviceProtection | How one device holds the key that lets a vault be reopened without asking for the password again -- the port's half of "remember this device". | 
Ed25519 |  | com.codename1.security.Ed25519 | Ed25519 signatures (RFC 8032): the signatures of Solana, Cardano, Stellar, Tezos, SSH keys and many protocols beside. | 
EngineContext |  | com.codename1.security.shield.spi.EngineContext | The narrow set of framework services lent to a ShieldEngine. | 
FailureMode |  | com.codename1.security.shield.FailureMode | What a protected host should do when a token cannot be obtained. | 
Hardening |  | com.codename1.security.hardening.Hardening | Read-only reporting of whether this build was hardened, and with what. | 
Hash | SHA-256, MD5, hash, digest, MessageDigest, CryptoKit hash | com.codename1.security.Hash | Streaming and one-shot cryptographic hash (message digest) functions. | 
Hkdf |  | com.codename1.security.Hkdf | HMAC-based key derivation (HKDF), per RFC 5869. | 
Hmac | HMAC, message authentication code, sign request | com.codename1.security.Hmac | Keyed-hash message authentication (HMAC, RFC 2104) on top of any hash algorithm supported by Hash. | 
HostPolicy |  | com.codename1.security.shield.HostPolicy | What the shield does for a given host: whether to attach an attestation token, whether to enforce certificate pins, and what to do when a token cannot be obtained. | 
HybridKem |  | com.codename1.security.HybridKem | A hybrid post-quantum key encapsulation: X25519 and ML-KEM-768 combined, so the shared key stays secret as long as EITHER of them holds. | 
HybridSignature |  | com.codename1.security.HybridSignature | A composite signature of Ed25519 and ML-DSA-65: a signature is valid only when both halves verify, so it stays secure while either algorithm holds. | 
Jwt | JWT, JSON web token, decode token, verify token | com.codename1.security.Jwt | JSON Web Token (RFC 7519) signing and verification. | 
KdfProfile |  | com.codename1.security.vault.KdfProfile | The portable password key derivation this package uses, as a versioned profile rather than a set of numbers each caller picks. | 
Key |  | com.codename1.security.Key | Common base for every key type in the security package -- SecretKey for symmetric algorithms, PublicKey and PrivateKey for asymmetric ones. | 
KeyAgreement |  | com.codename1.security.KeyAgreement | Elliptic-curve Diffie-Hellman key agreement over P-256. | 
KeyGenerator |  | com.codename1.security.KeyGenerator | Generates fresh cryptographic key material. | 
KeyHandle |  | com.codename1.security.vault.KeyHandle | A key you can use and cannot read. | 
KeyPair |  | com.codename1.security.KeyPair | A matched pair of PublicKey / PrivateKey. | 
KeyUsage |  | com.codename1.security.vault.KeyUsage | What a KeyHandle is allowed to do. | 
MlDsa65 |  | com.codename1.security.MlDsa65 | ML-DSA-65, the module-lattice digital signature algorithm of FIPS 204, in pure Java. | 
MlKem768 |  | com.codename1.security.MlKem768 | ML-KEM-768, the module-lattice key encapsulation mechanism of FIPS 203, in pure Java. | 
NativeCryptoEngine |  | com.codename1.security.NativeCryptoEngine | The CryptoEngine of the ParparVM targets (iOS, macOS, native Windows and Linux, and the backend): secp256k1, Schnorr, Ed25519 and Keccak run in the linked C kernels, everything else goes to the engine it wraps. | 
Otp | TOTP, HOTP, two factor code, authenticator app code, 2FA | com.codename1.security.Otp | Counter-based (HOTP, RFC 4226) and time-based (TOTP, RFC 6238) one-time password generators. | 
Pbkdf2 |  | com.codename1.security.Pbkdf2 | PBKDF2 (RFC 8018) with HMAC-SHA-256 or HMAC-SHA-512: the password hash of key stores and vaults, and with SHA-512 and 2048 iterations the seed of a BIP-39 mnemonic. | 
PinSet |  | com.codename1.security.shield.PinSet | An immutable set of certificate pins, keyed by host, as published by the attestation service. | 
PortCryptoEngine |  | com.codename1.security.PortCryptoEngine | The client's default CryptoEngine: PBKDF2 goes to the port's native derivation (CodenameOneImplementation#pbkdf2), everything else runs in Java, and the asynchronous CryptoBatch calls answer on the EDT. | 
PrivateKey |  | com.codename1.security.PrivateKey | A private key -- paired with a PublicKey to form a key pair. | 
Protection |  | com.codename1.security.vault.Protection | One protection a store or a key either has or does not have. | 
ProtectionReport |  | com.codename1.security.vault.ProtectionReport | What a store, a key or a vault actually provides, one Protection at a time. | 
PublicKey |  | com.codename1.security.PublicKey | A public key -- paired with a PrivateKey to form a key pair. | 
Schnorr |  | com.codename1.security.Schnorr | BIP-340 Schnorr signatures over secp256k1: the signatures of Bitcoin's Taproot (key-path spends, P2TR) and of Nostr events. | 
Secp256k1 |  | com.codename1.security.Secp256k1 | ECDSA over the secp256k1 curve, the signature scheme of Bitcoin and Ethereum, written in portable Java so a wallet can sign on the device and a server can verify or sign with the same class. | 
SecretKey |  | com.codename1.security.SecretKey | A symmetric secret key. | 
Secrets |  | com.codename1.security.Secrets | Runtime access to the secrets your app needs (API keys such as a Google Maps key) WITHOUT shipping them inside the binary, where they are trivially extractable. | 
SecureEnvelope |  | com.codename1.security.vault.SecureEnvelope | The one encrypted-blob format this package writes, and the only one it reads. | 
SecureKeyboard |  | com.codename1.security.SecureKeyboard | An on-screen keyboard drawn by the application itself, for fields a keylogging keyboard must never see. | 
SecureRandom | secure random, random bytes, nonce | com.codename1.security.SecureRandom | Cryptographically secure random number generator. | 
SecureStorage | Keychain, Keystore, EncryptedSharedPreferences, flutter_secure_storage, secure storage, store API key, store token securely | com.codename1.security.SecureStorage | Biometric-gated secure storage backed by the platform keychain. | references/ai-and-speech.md
SecureStorageDeviceProtection |  | com.codename1.security.vault.SecureStorageDeviceProtection | The DeviceProtection every port gets when it does not supply one of its own: a random wrapping key in SecureStorage, and AES-GCM performed in shared code. | 
Sha3 |  | com.codename1.security.Sha3 | SHA-3 hashes and SHAKE extendable-output functions (FIPS 202), in pure Java. | 
ShieldConfig |  | com.codename1.security.shield.ShieldConfig | Configuration for AppShield#init(ShieldConfig). | 
ShieldEngine |  | com.codename1.security.shield.spi.ShieldEngine | The service-provider seam between the public shield API and the attestation engine that implements it. | 
ShieldEngineRegistry |  | com.codename1.security.shield.spi.ShieldEngineRegistry | Where the attestation engine registers itself. | 
ShieldException |  | com.codename1.security.shield.ShieldException | Raised when a shield operation cannot produce a usable token, or when a request to a protected host is refused because its certificate chain matched no configured pin. | 
ShieldListener |  | com.codename1.security.shield.ShieldListener | Callback for shield state changes. | 
ShieldSignal |  | com.codename1.security.shield.ShieldSignal | One runtime self-protection observation, such as "a hooking framework is loaded". | 
ShieldSignals |  | com.codename1.security.shield.ShieldSignals | Collection point for runtime self-protection observations. | 
ShieldStatus |  | com.codename1.security.shield.ShieldStatus | Outcome of a shield operation. | 
ShieldToken |  | com.codename1.security.shield.ShieldToken | A short-lived attestation token, ready to be attached to a request. | 
Signature |  | com.codename1.security.Signature | Digital signature creation and verification. | 
TapjackingPolicy |  | com.codename1.security.TapjackingPolicy | What the framework should do about a touch that arrives while another application's window is drawn over this app. | 
UnlockPolicy |  | com.codename1.security.vault.UnlockPolicy | How a vault may be reopened, chosen by the application and explained to the user. | 
Vault | encrypted vault, key management, hardware backed keys, secure enclave | com.codename1.security.vault.Vault | A password-protected store an application opens once and then uses, without choosing a cipher, a nonce, a KDF or a wrapping scheme. | 
VaultCapabilities |  | com.codename1.security.vault.VaultCapabilities | What this device can do, asked before an application offers the user a choice. | 
VaultError |  | com.codename1.security.vault.VaultError | Why a vault or protected-storage operation failed, as a code rather than a message. | 
VaultException |  | com.codename1.security.vault.VaultException | The failure every vault and protected-storage operation reports, carrying a VaultError rather than only a message. | 
VaultOptions |  | com.codename1.security.vault.VaultOptions | What a caller insists on when opening or enrolling a vault. | 
X25519 |  | com.codename1.security.X25519 | X25519 Diffie-Hellman (RFC 7748), in pure Java. | 
