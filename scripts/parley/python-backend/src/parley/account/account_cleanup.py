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

"""``AccountCleanup``: everything an account owns, removed when it closes."""
from sqlalchemy import delete, or_, select

from parley.chat import conversations
from parley.domain import (CallLine, CallRecord, ContactBlock, Device, Envelope, LiveTicket, MediaBlob, MessageLog,
                          OneTimePreKey, PhoneCode, Preference, ProfilePhoto, PushDevice, Report)


def remove_everything_of(s, username):
    # Leaving every conversation first: it hands a group on to another
    # admin, and says so to the members still in it.
    conversations.remove_from_all(s, username)
    for device in s.scalars(select(Device.id).where(Device.username == username)).all():
        s.execute(delete(OneTimePreKey).where(OneTimePreKey.device_id == device))
    s.execute(delete(Device).where(Device.username == username))
    s.execute(delete(Envelope).where(Envelope.recipient == username))
    s.execute(delete(ContactBlock).where(ContactBlock.blocker == username))
    s.execute(delete(ContactBlock).where(ContactBlock.blocked == username))
    s.execute(delete(Report).where(Report.reporter == username))
    s.execute(delete(MediaBlob).where(MediaBlob.owner == username))
    s.execute(delete(ProfilePhoto).where(ProfilePhoto.username == username))
    s.execute(delete(PushDevice).where(PushDevice.username == username))
    # The other side of a live call holds a line too, and nothing else
    # would ever free it once the call record is gone.
    live = s.scalars(select(CallRecord.id).where(or_(CallRecord.caller == username, CallRecord.callee == username))
                     .where(CallRecord.ended_at == 0)).all()
    for call_id in live:
        s.execute(delete(CallLine).where(CallLine.call_id == call_id))
    s.execute(delete(CallRecord).where(or_(CallRecord.caller == username, CallRecord.callee == username)))
    s.execute(delete(CallLine).where(CallLine.id == username))
    s.execute(delete(MessageLog).where(MessageLog.sender == username))
    s.execute(delete(Preference).where(Preference.username == username))
    s.execute(delete(PhoneCode).where(PhoneCode.username == username))
    s.execute(delete(LiveTicket).where(LiveTicket.username == username))
