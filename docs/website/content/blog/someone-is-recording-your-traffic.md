---
title: "Someone Is Recording Your Traffic to Read It Later"
slug: someone-is-recording-your-traffic
url: /blog/someone-is-recording-your-traffic/
date: '2027-01-07'
author: Shai Almog
description: "Traffic recorded today can be decrypted once large quantum computers exist. Codename One now has hybrid post-quantum key exchange and signatures, plus Argon2id, in portable Java that works from Java and Python on every platform. App secrets can also require an App Shield token."
feed_html: "<img src=\"https://www.codenameone.com/blog/someone-is-recording-your-traffic.jpg\" alt=\"They're recording it to read it later\" /> Encrypt for the computers that don't exist yet: ML-KEM with X25519, ML-DSA with Ed25519, and Argon2id, from Java and Python."
series: ["release-2027-01-01"]
---

![They're recording it to read it later](/blog/someone-is-recording-your-traffic.jpg)

How long does your data have to stay secret? A session token needs an hour. A medical record needs a lifetime. So do a source's name, a custody agreement and the chat where two founders discuss selling the company.

Storage is cheap. Anyone who can copy encrypted traffic can keep it, and wait. Once somebody has a large enough quantum computer, the key exchanges we've relied on for decades fall, and everything in that archive opens. The attack has a name, "harvest now, decrypt later", and the harvest part needs no quantum computer at all.

The people who do this for a living have moved. Signal [added post-quantum key agreement](https://signal.org/blog/pqxdh/) in 2023. NIST has published [its plan for retiring today's algorithms](https://csrc.nist.gov/pubs/ir/8547/final). If your app promises privacy, your users will ask you about this.

You can have an answer by lunch.

## Lock a message twice

`HybridKem` agrees on a key with two algorithms at once: X25519, which has been tested by everybody for years, and ML-KEM-768, the post-quantum standard from [FIPS 203](https://csrc.nist.gov/pubs/fips/203/final). An attacker has to break both. If the new math turns out to have a hole, the old one still stands, and the other way around.

{{< code-langs >}}
```java
import com.codename1.security.*;

// Once, on the recipient's phone. The private key never leaves it.
byte[][] recipient = HybridKem.generateKeyPair();      // {publicKey, privateKey}

// The sender has only the public key.
byte[][] sealed = HybridKem.encapsulate(recipient[0]); // {key, ciphertext}
byte[] nonce = SecureRandom.bytes(12);
byte[] message = Cipher.aesEncrypt(Cipher.AES_GCM, new SecretKey("AES", sealed[0]), nonce, null,
        "Lab results attached".getBytes());

// The recipient gets ciphertext, nonce and message.
byte[] key = HybridKem.decapsulate(recipient[1], sealed[1]);
byte[] plain = Cipher.aesDecrypt(Cipher.AES_GCM, new SecretKey("AES", key), nonce, null, message);
System.out.println(new String(plain));
new Label("done")
```
```python
from java.com.codename1.security import Cipher, HybridKem, SecretKey, SecureRandom
from java.com.codename1.ui import Label

# Once, on the recipient's phone. The private key never leaves it.
public_key, private_key = HybridKem.generateKeyPair()

# The sender has only the public key.
sealed_key, ciphertext = HybridKem.encapsulate(public_key)
nonce = SecureRandom.bytes(12)
message = Cipher.aesEncrypt(Cipher.AES_GCM, SecretKey("AES", sealed_key), nonce, None,
                            b"Lab results attached")

# The recipient gets ciphertext, nonce and message.
key = HybridKem.decapsulate(private_key, ciphertext)
plain = Cipher.aesDecrypt(Cipher.AES_GCM, SecretKey("AES", key), nonce, None, message)
print(bytes(plain).decode())
label = Label("done")
```
{{< /code-langs >}}

**[Run it in the Playground](/playground/?lang=python&code=ZnJvbSBqYXZhLmNvbS5jb2RlbmFtZTEuc2VjdXJpdHkgaW1wb3J0IENpcGhlciwgSHlicmlkS2VtLCBTZWNyZXRLZXksIFNlY3VyZVJhbmRvbQpmcm9tIGphdmEuY29tLmNvZGVuYW1lMS51aSBpbXBvcnQgTGFiZWwKCiMgT25jZSwgb24gdGhlIHJlY2lwaWVudCdzIHBob25lLiBUaGUgcHJpdmF0ZSBrZXkgbmV2ZXIgbGVhdmVzIGl0LgpwdWJsaWNfa2V5LCBwcml2YXRlX2tleSA9IEh5YnJpZEtlbS5nZW5lcmF0ZUtleVBhaXIoKQoKIyBUaGUgc2VuZGVyIGhhcyBvbmx5IHRoZSBwdWJsaWMga2V5LgpzZWFsZWRfa2V5LCBjaXBoZXJ0ZXh0ID0gSHlicmlkS2VtLmVuY2Fwc3VsYXRlKHB1YmxpY19rZXkpCm5vbmNlID0gU2VjdXJlUmFuZG9tLmJ5dGVzKDEyKQptZXNzYWdlID0gQ2lwaGVyLmFlc0VuY3J5cHQoQ2lwaGVyLkFFU19HQ00sIFNlY3JldEtleSgiQUVTIiwgc2VhbGVkX2tleSksIG5vbmNlLCBOb25lLAogICAgICAgICAgICAgICAgICAgICAgICAgICAgYiJMYWIgcmVzdWx0cyBhdHRhY2hlZCIpCgojIFRoZSByZWNpcGllbnQgZ2V0cyBjaXBoZXJ0ZXh0LCBub25jZSBhbmQgbWVzc2FnZS4Ka2V5ID0gSHlicmlkS2VtLmRlY2Fwc3VsYXRlKHByaXZhdGVfa2V5LCBjaXBoZXJ0ZXh0KQpwbGFpbiA9IENpcGhlci5hZXNEZWNyeXB0KENpcGhlci5BRVNfR0NNLCBTZWNyZXRLZXkoIkFFUyIsIGtleSksIG5vbmNlLCBOb25lLCBtZXNzYWdlKQpwcmludChieXRlcyhwbGFpbikuZGVjb2RlKCkpCmxhYmVsID0gTGFiZWwoImRvbmUiKQo)**. It prints the decrypted message.

In a real app the public key comes from another device, so make sure it's the right one. A server that can swap the key can read the message. Let the two people compare a hash of the key in person or over a call, or ship the key inside your app.

{{< mermaid >}}
sequenceDiagram
    participant S as Sender
    participant R as Recipient
    R->>S: Public key (1.2 KB)
    Note over S: X25519 and ML-KEM-768 make one key
    S->>R: Ciphertext, nonce and encrypted message
    Note over R: The private key recovers the same key
{{< /mermaid >}}

Use it for what your server shouldn't be able to read: messages between users, backups, documents that wait on a server for the other side. TLS still does its job on the way there.

## Sign a contract that outlives the computer

A signature on a ten-year lease has to be worth something in year ten. `HybridSignature` signs with Ed25519 and ML-DSA-65, and both have to verify:

{{< code-langs >}}
```java {class="cn1-no-try"}
byte[][] signer = HybridSignature.generateKeyPair(); // {publicKey, privateKey}
byte[] document = "Pay 100 to Alice".getBytes();
byte[] context = "invoice v1".getBytes();

byte[] signature = HybridSignature.sign(signer[1], document, context);
boolean valid = HybridSignature.verify(document, signature, signer[0], context);
```
```python
from java.com.codename1.security import HybridSignature

signer = HybridSignature.generateKeyPair()  # [publicKey, privateKey]
document = b"Pay 100 to Alice"
context = b"invoice v1"

signature = HybridSignature.sign(signer[1], document, context)
valid = HybridSignature.verify(document, signature, signer[0], context)
```
{{< /code-langs >}}

Change 100 to 900 and `valid` is false. The context keeps a signature made for an invoice from being accepted as something else.

Post-quantum keys are big. A public key for key exchange is 1,216 bytes, a signature 3,373. That's nothing for a document and a lot for a QR code, so plan for it. The hybrid formats are ours, so use them where you control both ends. If a protocol names a single algorithm, `MlKem768`, `MlDsa65`, `X25519` and `Sha3` are there on their own.

## Passwords are the weak spot

Nobody needs a quantum computer for `Summer2026!`. They need a graphics card and your database.

`Argon2` makes each guess cost memory as well as time, and memory is what graphics cards are short of:

{{< code-langs >}}
```java {class="cn1-no-try"}
byte[] password = "correct horse battery staple".getBytes();
byte[] salt = SecureRandom.bytes(16);                // store it beside the result
byte[] key = Argon2.argon2id(password, salt, 2, 19 * 1024, 1, 32);
```
```python
from java.com.codename1.security import Argon2, SecureRandom

password = b"correct horse battery staple"
salt = SecureRandom.bytes(16)              # store it beside the result
key = Argon2.argon2id(password, salt, 2, 19 * 1024, 1, 32)
```
{{< /code-langs >}}

That's two passes over 19 MB. It's slow on purpose, so call it off the UI thread and time it on your oldest phone. Store the numbers next to the salt and you can raise them in a few years.

All of it is portable Java, so you get the same bytes on an iPhone, on Android, in the browser and on a desktop. There's no native library to add.

## Is it really your app asking?

You moved the Maps key out of the binary and into our vault. Good. But by default, what opens the vault is a build key, and that one is in the binary. Somebody patient can take it out and ask for your secrets like your app does.

On the Enterprise plan you can now close that door. Require an **App Shield** token, and a secret goes only to a genuine copy of your app on an attested device:

![The Secrets page of the build console, choosing what each app needs to fetch its secrets](/blog/media-0101/console-secrets-access.png)

Your code stays the same. `Secrets.get("maps.key")` sends the token by itself once `AppShield.init` has run.

Don't flip the switch on launch day. Older versions of your app don't send a token and lose access, so wait until most users have updated. The console won't let you start before a real device has been attested, and it warns you about the platform you forgot. A device that already fetched a secret keeps its copy, so change the secret itself if the old one has to stop working. Desktop and web builds can't send a token, so leave this off for an app that fetches secrets there. A key your users must never see belongs on your server, because whatever reaches a device can be read by the person holding it. The [console chapter](/developer-guide/buildcloud-console/#console-secrets) goes through the steps.

## Start with one thing

Ask what in your app would still hurt if it leaked in 2040. Encrypt that first. The [security chapter](/developer-guide/security/) has the whole API.

## That was the first week of 2027

On Friday I told you to [love the vibe coders](/blog/how-i-learned-to-stop-worrying-and-love-the-vibe-coders/). Since then we got past Apple's reviewers, went down to a basement, let users write their own rules, put the app behind one link, and wrote it in Python without installing anything.

Two things to do before the next one:

- **[Build something in Vibe](https://cloud.codenameone.com/vibe/)** and tell us what's missing. It's in beta, and your feedback decides what we add.
- **[Join the Instant beta](https://cloud.codenameone.com/beta/LY5FvnF3TakTmZ_1POmbISGEbWTzJ28y)** and run your own code on your own iPhone today.

See you on Friday.
