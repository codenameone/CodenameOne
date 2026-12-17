"""One message of a conversation as this device keeps it."""
from parley.crypto import codec

TEXT = "text"
IMAGE = "image"
VIDEO = "video"
VOICE = "voice"
FILE = "file"
SYSTEM = "system"

# Where a message of this device's stands: only ever moves up, except to FAILED.
FAILED = -1
SENDING = 0
SENT = 1
DELIVERED = 2
READ = 3


class Message:
    def __init__(self):
        # The id the sender gave it, unique among the sender's messages.
        self.clientId = ""
        self.sender = ""
        self.kind = TEXT
        self.text = ""
        self.at = 0
        self.expiresAt = 0
        self.media = None
        self.replyTo = ""
        self.replyText = ""
        self.reactions = {}
        self.edited = False
        self.deleted = False
        self.status = SENT
        # Sent in the clear, to a chat bridged to another network.
        self.plain = False

    def key(self):
        """Names the message across devices: its sender and the id it gave it."""
        return self.sender + "/" + self.clientId

    def mine(self, me):
        return self.sender == me

    def toMap(self):
        out = {
            "cid": self.clientId, "from": self.sender, "kind": self.kind, "text": self.text,
            "at": self.at, "exp": self.expiresAt,
            "reply": self.replyTo, "replyText": self.replyText,
            "reactions": dict(self.reactions),
            "edited": "1" if self.edited else "", "deleted": "1" if self.deleted else "",
            "status": self.status, "plain": "1" if self.plain else "",
        }
        if self.media is not None:
            out["media"] = self.media
        return out


def fromMap(stored):
    out = Message()
    out.clientId = codec.string(stored.get("cid"))
    out.sender = codec.string(stored.get("from"))
    out.kind = codec.string(stored.get("kind"))
    out.text = codec.string(stored.get("text"))
    out.at = codec.num(stored.get("at"))
    out.expiresAt = codec.num(stored.get("exp"))
    media = stored.get("media")
    if isinstance(media, dict):
        out.media = media
    out.replyTo = codec.string(stored.get("reply"))
    out.replyText = codec.string(stored.get("replyText"))
    reactions = stored.get("reactions")
    if isinstance(reactions, dict):
        for name, value in reactions.items():
            out.reactions[name] = codec.string(value)
    out.edited = stored.get("edited") == "1"
    out.deleted = stored.get("deleted") == "1"
    out.status = codec.num(stored.get("status"))
    out.plain = stored.get("plain") == "1"
    return out
