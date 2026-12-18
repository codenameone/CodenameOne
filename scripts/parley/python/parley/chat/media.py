"""Attachments. A file is sealed on this device with a key of its own before
it is uploaded, so the server stores bytes it cannot read; the key travels
inside the end-to-end encrypted message that carries the attachment. The
sealed bytes are kept in a size-capped cache so that an image seen once is not
fetched again."""
from java.com.codename1.appkit import Net
from java.com.codename1.io import FileSystemStorage, Storage, Util
from java.com.codename1.security import Cipher, Hash, Hmac, SecretKey, SecureRandom
from java.com.codename1.ui import EncodedImage, Image
from java.com.codename1.ui.util import ImageIO
from java.com.codenameone.examples.parley.api import MediaUploadDto
from java.java.io import ByteArrayOutputStream

from parley.crypto import codec

CACHE_BYTES = 64 * 1024 * 1024
_CACHE_INDEX = "parley-media-cache"
# What one message may carry; the server's body limit minus the envelope around it.
MAX_BYTES = 16 * 1024 * 1024 - 16
_THUMB = 160


def upload(path, mime, name, durationMillis, done, failed):
    """Seals the file at ``path`` and uploads it; ``done(media)`` gets the
    description the message carries: id, key, iv, digest, mime, size, name."""
    try:
        plain = _read(path)
    except OSError:
        failed(0, "That file could not be read.")
        return
    if plain is None:
        failed(413, "Attachments are limited to 16 MB.")
        return
    key = bytes(SecureRandom.bytes(32))
    nonce = bytes(SecureRandom.bytes(12))
    sealed = bytes(Cipher.aesEncrypt(Cipher.AES_GCM, SecretKey("AES", key), nonce, None, plain))
    media = {
        "key": codec.b64(key), "iv": codec.b64(nonce),
        "digest": codec.b64(Hash.sha256(sealed)),
        "mime": mime, "size": len(plain), "name": "" if name is None else name,
    }
    if durationMillis > 0:
        media["duration"] = durationMillis
    if mime.startswith("image/"):
        thumb = _thumbnail(plain)
        if thumb is not None:
            media["thumb"] = thumb

    def uploaded(ref):
        media["id"] = ref.id()
        _cache(ref.id(), sealed)
        done(media)

    from parley.net import api
    api.media().upload(MediaUploadDto("application/octet-stream", codec.b64(sealed)),
                       Net.to(uploaded, failed))


def bytes_of(media, done, failed):
    """Delivers the plain bytes of an attachment, from the cache or the server."""
    mediaId = codec.string(media.get("id"))
    cached = _cached(mediaId)
    if cached is not None:
        plain = _open(media, cached)
        if plain is not None:
            done(plain)
            return

    def got(data):
        sealed = codec.unb64(data.data())
        plain = None if sealed is None else _open(media, sealed)
        if plain is None:
            failed(422, "That attachment was changed on the way, so it was not opened.")
            return
        _cache(mediaId, sealed)
        done(plain)

    from parley.net import api
    api.media().download(mediaId, Net.to(got, failed))


def file(media, done, failed):
    """Delivers a file path holding the attachment, for the platform to open."""
    def got(plain):
        from parley.ui import lang
        path = _tempDir() + codec.string(media.get("id")) + _extension(codec.string(media.get("mime")))
        out = None
        try:
            out = FileSystemStorage.getInstance().openOutputStream(path)
            out.write(plain)
        except OSError:
            Util.cleanup(out)
            FileSystemStorage.getInstance().delete(path)
            if failed is not None:
                failed(0, lang.tr("There is no room to open this"))
            return
        Util.cleanup(out)
        done(path)

    bytes_of(media, got, failed)


def cleanUp():
    """Deletes the decrypted files made for opening an attachment."""
    fs = FileSystemStorage.getInstance()
    directory = _tempDir()
    try:
        names = fs.listFiles(directory)
        for each in names or []:
            fs.delete(directory + each)
    except OSError:
        pass


def thumbImage(media):
    data = codec.unb64(media.get("thumb"))
    return None if data is None else EncodedImage.create(data)


def clearCache():
    storage = Storage.getInstance()
    for each in _cacheOrder():
        storage.deleteStorageFile("pm-" + each)
    for each in storage.listEntries() or []:
        if each.startswith("pm-"):
            storage.deleteStorageFile(each)
    storage.deleteStorageFile(_CACHE_INDEX)
    cleanUp()


def _tempDir():
    fs = FileSystemStorage.getInstance()
    directory = fs.getAppHomePath() + "parley-open/"
    if not fs.exists(directory):
        fs.mkdir(directory)
    return directory


def _extension(mime):
    for part, ext in (("mp4", ".mp4"), ("aac", ".m4a"), ("m4a", ".m4a"), ("wav", ".wav"), ("ogg", ".ogg"),
                      ("jpeg", ".jpg"), ("png", ".png"), ("pdf", ".pdf")):
        if part in mime:
            return ext
    return ".bin"


def _open(media, sealed):
    digest = codec.unb64(media.get("digest"))
    key = codec.unb64(media.get("key"))
    nonce = codec.unb64(media.get("iv"))
    if digest is None or key is None or nonce is None \
            or not Hmac.constantTimeEquals(digest, Hash.sha256(sealed)):
        return None
    try:
        return bytes(Cipher.aesDecrypt(Cipher.AES_GCM, SecretKey("AES", key), nonce, None, sealed))
    except RuntimeError:
        return None


def _thumbnail(plain):
    try:
        full = Image.createImage(plain, 0, len(plain))
        w = full.getWidth()
        h = full.getHeight()
        if w <= 0 or h <= 0:
            return None
        scale = min(1.0, _THUMB / float(max(w, h)))
        small = full.scaled(max(1, int(w * scale)), max(1, int(h * scale)))
        out = ByteArrayOutputStream()
        io = ImageIO.getImageIO()
        if io is None:
            return None
        io.save(small, out, ImageIO.FORMAT_JPEG, 0.6)
        return codec.b64(out.toByteArray())
    except (OSError, RuntimeError):
        return None


def _read(path):
    fs = FileSystemStorage.getInstance()
    if fs.getLength(path) > MAX_BYTES:
        return None
    stream = None
    try:
        stream = fs.openInputStream(path)
        data = bytes(Util.readInputStream(stream))
        if len(data) > MAX_BYTES:
            return None
        return data
    finally:
        Util.cleanup(stream)


def _cache(mediaId, sealed):
    storage = Storage.getInstance()
    out = None
    try:
        out = storage.createOutputStream("pm-" + mediaId)
        out.write(sealed)
    except OSError:
        # Not cached; it is fetched again next time.
        Util.cleanup(out)
        storage.deleteStorageFile("pm-" + mediaId)
        return
    Util.cleanup(out)
    _touch(mediaId)
    order = _cacheOrder()
    total = 0
    for i in range(len(order) - 1, -1, -1):
        each = order[i]
        total += storage.entrySize("pm-" + each) if storage.exists("pm-" + each) else 0
        if total > CACHE_BYTES and i < len(order) - 1:
            storage.deleteStorageFile("pm-" + each)
            del order[i]
    _writeOrder(order)


def _cacheOrder():
    stored = Storage.getInstance().readObject(_CACHE_INDEX)
    if isinstance(stored, str):
        parsed = codec.parse(stored)
        if parsed is not None and isinstance(parsed.get("ids"), list):
            return [each for each in parsed["ids"] if isinstance(each, str)]
    return []


def _writeOrder(order):
    Storage.getInstance().writeObject(_CACHE_INDEX, codec.dumps({"ids": order}))


def _touch(mediaId):
    order = _cacheOrder()
    if mediaId in order:
        order.remove(mediaId)
    order.append(mediaId)
    _writeOrder(order)


def _cached(mediaId):
    if not Storage.getInstance().exists("pm-" + mediaId):
        return None
    _touch(mediaId)
    stream = None
    try:
        stream = Storage.getInstance().createInputStream("pm-" + mediaId)
        return bytes(Util.readInputStream(stream))
    except OSError:
        return None
    finally:
        Util.cleanup(stream)
