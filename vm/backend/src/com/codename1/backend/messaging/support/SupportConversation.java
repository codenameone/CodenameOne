/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.backend.messaging.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A support conversation between one visitor and the team, from an app or the
/// web widget.
public final class SupportConversation {
    /// Where the conversation stands.
    public enum Status {
        /// Being answered by the assistant, or by an agent who has replied.
        OPEN,
        /// Waiting for an agent.
        PENDING,
        /// Finished.
        CLOSED
    }

    private final String id;
    private String visitorId;
    private final String channel;
    private final long createdAt;
    private String visitorName;
    private String email;
    private Status status = Status.OPEN;
    private boolean humanMode;
    private String assignedAgent;
    private long updatedAt;
    private String pushTarget;
    private int unreadForAgents;
    /// Increments since load, merged onto the current row unless an absolute
    /// value was set.
    private int unreadDelta;
    // Unread is a watermark, not a count a save overwrites: unreadSeq counts
    // every visitor message ever, readSeq is how many of them the agents have
    // read. A receipt raises readSeq to what its copy had seen, so two
    // overlapping receipts clear the same messages once, and a message
    // stored meanwhile stays above the mark and unread.
    private long unreadSeq;
    private long readSeq;
    // The id of the message the preview shows: an older message saved late
    // never replaces a newer preview.
    private long previewSeq;
    // Set by the last applyChangesTo when the locked row refused a change
    // (another account bound the conversation, or it was already rated).
    private boolean rejected;
    // Set by the last applyChangesTo when the locked row had been erased.
    private boolean erasedRow;
    // Tag edits since load, replayed on the current row rather than
    // replacing its list with this copy's stale one.
    private final List<String> tagsAdded = new ArrayList<String>();
    private final List<String> tagsRemoved = new ArrayList<String>();
    // copy() takes every field as it is, not as a change.
    private boolean wholeCopy;
    private long visitorSeenAt;
    private String lastPreview = "";

    /// A conversation.
    ///
    /// #### Parameters
    ///
    /// - `id`: unique, unguessable; it is the visitor's credential for it
    ///
    /// - `visitorId`: the visitor, stable across their conversations
    ///
    /// - `channel`: `app` or `web`
    ///
    /// - `createdAt`: milliseconds since the epoch
    public SupportConversation(String id, String visitorId, String channel, long createdAt) {
        this.id = id;
        this.visitorId = visitorId;
        this.channel = channel == null ? "app" : channel;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /// Its id.
    public String getId() {
        return id;
    }

    /// The visitor.
    public String getVisitorId() {
        return visitorId;
    }

    /// `app` or `web`.
    public String getChannel() {
        return channel;
    }

    /// When it started.
    public long getCreatedAt() {
        return createdAt;
    }

    /// The visitor's name, or null.
    public String getVisitorName() {
        return visitorName;
    }

    /// Sets the visitor's name.
    public void setVisitorName(String name) {
        visitorName = name;
        dirty |= D_NAME;
    }

    /// The visitor's email address, or null when not collected yet.
    public String getEmail() {
        return email;
    }

    /// Sets the email address.
    public void setEmail(String email) {
        this.email = email;
        this.emailVerified = false;
        dirty |= D_EMAIL;
    }

    /// Where it stands.
    public Status getStatus() {
        return status;
    }

    /// Sets where it stands.
    public void setStatus(Status status) {
        this.status = status;
        dirty |= D_STATUS;
    }

    /// True once a person has taken over from the assistant.
    public boolean isHumanMode() {
        return humanMode;
    }

    /// Hands the conversation to people, or back to the assistant.
    public void setHumanMode(boolean human) {
        humanMode = human;
        dirty |= D_HUMAN;
    }

    /// The agent it is assigned to, or null.
    public String getAssignedAgent() {
        return assignedAgent;
    }

    /// Assigns it.
    public void setAssignedAgent(String agent) {
        assignedAgent = agent;
        dirty |= D_ASSIGNED;
    }

    /// When it last changed.
    public long getUpdatedAt() {
        return updatedAt;
    }

    /// Records a change.
    public void setUpdatedAt(long t) {
        updatedAt = t;
        dirty |= D_UPDATED;
    }

    /// The visitor's device key for push notifications, or null.
    public String getPushTarget() {
        return pushTarget;
    }

    /// Sets the device key.
    public void setPushTarget(String deviceKey) {
        pushTarget = deviceKey;
        dirty |= D_PUSH;
    }

    /// Visitor messages no agent has read.
    public int getUnreadForAgents() {
        return unreadForAgents;
    }

    /// Sets the agents' unread count.
    public void setUnreadForAgents(int n) {
        unreadForAgents = n;
        readSeq = unreadSeq - n;
        dirty |= D_UNREAD;
    }

    /// Counts one more visitor message no agent has read. Saved as an
    /// increment, so two messages handled at once both count.
    public void addUnreadForAgents() {
        unreadForAgents++;
        unreadSeq++;
        unreadDelta++;
    }

    /// When the visitor last had the conversation open.
    public long getVisitorSeenAt() {
        return visitorSeenAt;
    }

    /// Records that the visitor has it open.
    public void setVisitorSeenAt(long t) {
        visitorSeenAt = t;
        dirty |= D_SEEN;
    }

    /// The start of the last message, for a list.
    public String getLastPreview() {
        return lastPreview;
    }

    /// Sets the preview.
    public void setLastPreview(String preview) {
        lastPreview = preview == null ? "" : preview;
        dirty |= D_PREVIEW;
    }

    /// Sets the preview to message `messageId`'s text; a save keeps the
    /// stored preview when it shows a later message.
    public void setLastPreview(String preview, long messageId) {
        setLastPreview(preview);
        previewSeq = messageId;
    }

    /// True when the last save refused this copy's account binding or
    /// rating, because the stored row already had a different one.
    public boolean lastSaveRejected() {
        return rejected;
    }

    /// Whether the account this conversation was tied to was erased
    /// ([SupportService#forgetAccount]), as far as this copy knows: when it was loaded, or
    /// when it was last saved. Nothing personal may be stored in it again.
    boolean isForgotten() {
        return erasedRow || forgotten(visitorId);
    }

    static boolean forgotten(String visitor) {
        return visitor != null && (visitor.startsWith(SupportService.FORGOTTEN_VISITOR)
                || visitor.startsWith(SupportService.FORGETTING_VISITOR));
    }

    // What this copy changed since it was loaded, so a store that keeps rows
    // elsewhere writes only those fields over the current row; writing the whole
    // stale copy back would undo what another request saved in between.
    static final int D_NAME = 1 << 0;
    static final int D_EMAIL = 1 << 1;
    static final int D_STATUS = 1 << 2;
    static final int D_HUMAN = 1 << 3;
    static final int D_ASSIGNED = 1 << 4;
    static final int D_UPDATED = 1 << 5;
    static final int D_PUSH = 1 << 6;
    static final int D_UNREAD = 1 << 7;
    static final int D_SEEN = 1 << 8;
    static final int D_PREVIEW = 1 << 9;
    static final int D_PRIORITY = 1 << 10;
    static final int D_SNOOZE = 1 << 11;
    static final int D_AGENT_SEEN = 1 << 12;
    static final int D_CLOSED = 1 << 13;
    static final int D_VISITOR_ID = 1 << 14;
    static final int D_ACCOUNT = 1 << 15;
    static final int D_RATING = 1 << 16;
    static final int D_CONTEXT = 1 << 17;
    static final int D_TAGS = 1 << 18;
    private int dirty;

    /// Forgets what changed; a store calls it once the row matches this copy.
    void clearDirty() {
        dirty = 0;
        unreadDelta = 0;
        tagsAdded.clear();
        tagsRemoved.clear();
    }

    /// An independent copy with no pending changes.
    SupportConversation copy() {
        SupportConversation n = new SupportConversation(id, visitorId, channel, createdAt);
        int d = dirty;
        int u = unreadDelta;
        dirty = ~0;
        unreadDelta = 0;
        wholeCopy = true;
        try {
            applyChangesTo(n);
        } finally {
            wholeCopy = false;
            dirty = d;
            unreadDelta = u;
        }
        n.clearDirty();
        return n;
    }

    /// Copies the fields this copy changed onto `target`, the current row.
    void applyChangesTo(SupportConversation target) {
        int d = dirty;
        rejected = false;
        // Erasing is final. A request that loaded the conversation before it was erased may
        // save after: what it knows of the visitor must not come back, nor reopen it.
        erasedRow = !wholeCopy && forgotten(target.visitorId);
        if (erasedRow) {
            rejected = (d & (D_ACCOUNT | D_RATING)) != 0;
            d &= ~(D_ACCOUNT | D_VISITOR_ID | D_NAME | D_EMAIL | D_PREVIEW | D_CONTEXT | D_TAGS
                    | D_RATING | D_PUSH | D_STATUS);
            if (target.visitorId.startsWith(SupportService.FORGETTING_VISITOR) && forgotten(visitorId)) {
                // the erasure's own last step, which lets go of the account
                d |= dirty & D_VISITOR_ID;
            }
        }
        boolean erasing = !wholeCopy && !erasedRow && (d & D_VISITOR_ID) != 0 && forgotten(visitorId);
        if (erasing) {
            // what others added since this copy was loaded goes too, seen or not
            target.context.clear();
            target.tags.clear();
        }
        // A binding is conditional on the locked row: two holders of a guest
        // conversation can both load it unbound, and the second account must
        // not take it (and its history) from the first. The account's name,
        // address and visitor id travel with the binding and are refused too.
        // Clearing the binding is not taking it: only erasing the account
        // (SupportService.forgetAccount) sets it back to none, and that lands.
        if (!wholeCopy && (d & D_ACCOUNT) != 0 && account != null && target.account != null
                && !target.account.equals(account)) {
            d &= ~(D_ACCOUNT | D_VISITOR_ID | D_NAME | D_EMAIL);
            rejected = true;
        }
        // One rating per conversation, checked where both racers meet; taking
        // a rating away (erasure) is not a second one.
        if (!wholeCopy && (d & D_RATING) != 0 && rating > 0 && target.rating > 0) {
            d &= ~D_RATING;
            rejected = true;
        }
        if ((d & D_VISITOR_ID) != 0) {
            target.visitorId = visitorId;
        }
        if ((d & D_NAME) != 0) {
            target.visitorName = visitorName;
        }
        // A visitor's own address is set once (SupportService.setEmail). The
        // check is repeated here, on the locked current row, so two requests
        // racing from copies that both saw no address cannot replace the
        // first one; a verified address from a sign-in always lands.
        if ((d & D_EMAIL) != 0 && (wholeCopy || emailVerified || target.email == null || email == null)) {
            target.email = email;
            target.emailVerified = emailVerified;
        }
        if ((d & D_STATUS) != 0) {
            target.status = status;
        }
        if ((d & D_HUMAN) != 0) {
            target.humanMode = humanMode;
        }
        if ((d & D_ASSIGNED) != 0) {
            target.assignedAgent = assignedAgent;
        }
        if ((d & D_UPDATED) != 0) {
            target.updatedAt = Math.max(target.updatedAt, updatedAt);
        }
        if ((d & D_PUSH) != 0) {
            target.pushTarget = pushTarget;
        }
        if (wholeCopy) {
            target.unreadForAgents = unreadForAgents;
            target.unreadSeq = unreadSeq;
            target.readSeq = readSeq;
        } else if ((d & D_UNREAD) != 0 || unreadDelta != 0) {
            target.unreadSeq += unreadDelta;
            if ((d & D_UNREAD) != 0) {
                target.readSeq = Math.max(target.readSeq, readSeq);
            }
            target.unreadForAgents = (int) Math.max(0, target.unreadSeq - target.readSeq);
        }
        if ((d & D_SEEN) != 0) {
            target.visitorSeenAt = Math.max(target.visitorSeenAt, visitorSeenAt);
        }
        if ((d & D_PREVIEW) != 0 && (wholeCopy || erasing || previewSeq >= target.previewSeq)) {
            target.lastPreview = lastPreview;
            target.previewSeq = erasing ? Math.max(previewSeq, target.previewSeq) : previewSeq;
        }
        if ((d & D_PRIORITY) != 0) {
            target.priority = priority;
        }
        if ((d & D_SNOOZE) != 0) {
            target.snoozedUntil = snoozedUntil;
        }
        if ((d & D_AGENT_SEEN) != 0) {
            target.agentSeenAt = Math.max(target.agentSeenAt, agentSeenAt);
        }
        if ((d & D_CLOSED) != 0) {
            target.closedAt = closedAt;
        }
        if ((d & D_ACCOUNT) != 0) {
            target.account = account;
        }
        if ((d & D_RATING) != 0) {
            target.rating = rating;
            target.ratingComment = ratingComment;
        }
        if ((d & D_CONTEXT) != 0) {
            target.context.clear();
            target.context.putAll(context);
        }
        if (wholeCopy) {
            target.tags.clear();
            target.tags.addAll(tags);
        } else if ((d & D_TAGS) != 0) {
            for (String t : tagsRemoved) {
                target.removeTagQuietly(t);
            }
            for (String t : tagsAdded) {
                if (!target.hasTag(t) && target.tags.size() < MAX_TAGS) {
                    target.tags.add(t);
                }
            }
        }
    }

    /// The most context entries a conversation keeps.
    public static final int MAX_CONTEXT = 40;
    /// The most tags a conversation keeps.
    public static final int MAX_TAGS = 20;

    private final Map<String, String> context = new LinkedHashMap<String, String>();
    private final List<String> tags = new ArrayList<String>();
    private String priority;
    private long snoozedUntil;
    private long agentSeenAt;

    /// Where the conversation comes from, as the client reported it: the page
    /// URL and title for the web widget, the app, its version, the platform,
    /// the device and the current screen for an app, plus anything the
    /// developer added. Untrusted text, for display only. The map is live and
    /// ordered; use [#putContext] to change it.
    public Map<String, String> getContext() {
        return context;
    }

    /// Records one context entry; a null or empty value removes it. Keys and
    /// values are cut to 64 and 512 characters, and entries past
    /// [#MAX_CONTEXT] are ignored.
    public void putContext(String key, String value) {
        if (key == null) {
            return;
        }
        String k = SupportService.cleanLine(key, 64);
        if (k.length() == 0) {
            return;
        }
        if (value == null || value.trim().length() == 0) {
            if (context.remove(k) != null) {
                dirty |= D_CONTEXT;
            }
            return;
        }
        if (!context.containsKey(k) && context.size() >= MAX_CONTEXT) {
            return;
        }
        context.put(k, SupportService.cleanLine(value, 512));
        dirty |= D_CONTEXT;
    }

    /// The conversation's tags, in the order they were added. Live; use
    /// [#addTag] and [#removeTag].
    public List<String> getTags() {
        return tags;
    }

    /// Adds a tag: trimmed, at most 32 characters, ignored when present.
    ///
    /// #### Returns
    ///
    /// true when it was added
    public boolean addTag(String tag) {
        String t = tag == null ? "" : SupportService.cleanLine(tag, 32);
        if (t.length() == 0 || tags.size() >= MAX_TAGS) {
            return false;
        }
        for (String x : tags) {
            if (x.equalsIgnoreCase(t)) {
                return false;
            }
        }
        tags.add(t);
        tagsAdded.add(t);
        dirty |= D_TAGS;
        return true;
    }

    /// Removes a tag, ignoring case.
    ///
    /// #### Returns
    ///
    /// true when it was there
    public boolean removeTag(String tag) {
        for (int i = 0; i < tags.size(); i++) {
            if (tags.get(i).equalsIgnoreCase(tag)) {
                tagsRemoved.add(tags.remove(i));
                dirty |= D_TAGS;
                return true;
            }
        }
        return false;
    }

    private boolean hasTag(String t) {
        for (String x : tags) {
            if (x.equalsIgnoreCase(t)) {
                return true;
            }
        }
        return false;
    }

    private void removeTagQuietly(String t) {
        for (int i = 0; i < tags.size(); i++) {
            if (tags.get(i).equalsIgnoreCase(t)) {
                tags.remove(i);
                return;
            }
        }
    }

    /// `high`, `urgent` or null for normal.
    public String getPriority() {
        return priority;
    }

    /// Sets the priority: `high` or `urgent`; anything else is normal.
    public void setPriority(String p) {
        priority = "high".equals(p) || "urgent".equals(p) ? p : null;
        dirty |= D_PRIORITY;
    }

    /// Until when the conversation is snoozed, or 0. A snoozed conversation
    /// leaves the agents' open list until then, or until the visitor writes.
    public long getSnoozedUntil() {
        return snoozedUntil;
    }

    /// Snoozes the conversation until a time, or 0 to wake it.
    public void setSnoozedUntil(long t) {
        snoozedUntil = t;
        dirty |= D_SNOOZE;
    }

    /// When an agent last read the conversation, for the visitor's "seen".
    public long getAgentSeenAt() {
        return agentSeenAt;
    }

    /// Records when an agent last read the conversation.
    public void setAgentSeenAt(long t) {
        agentSeenAt = t;
        dirty |= D_AGENT_SEEN;
    }

    private String account;
    private boolean emailVerified;
    private int rating;
    private long closedAt;

    /// When it was last resolved, or 0; what the resolution time is
    /// measured to, since later notes and campaigns move the update time.
    public long getClosedAt() {
        return closedAt;
    }

    /// Records when it was resolved.
    public void setClosedAt(long t) {
        closedAt = t;
        dirty |= D_CLOSED;
    }
    private String ratingComment;

    /// Moves the conversation to another visitor id; the desk does this when
    /// the visitor signs in, so their history follows the account.
    public void setVisitorId(String id) {
        visitorId = id;
        dirty |= D_VISITOR_ID;
    }

    /// The signed-in account this conversation belongs to, or null for an
    /// anonymous visitor. Once set, only that account can open it.
    public String getAccount() {
        return account;
    }

    /// Ties the conversation to a signed-in account.
    public void setAccount(String accountId) {
        account = accountId;
        dirty |= D_ACCOUNT;
    }

    /// Whether [#getEmail] came from a signed-in account. An address the
    /// visitor typed is a claim anyone could make.
    public boolean isEmailVerified() {
        return emailVerified;
    }

    /// Records an address that came from a signed-in account.
    public void setVerifiedEmail(String address) {
        email = address;
        emailVerified = address != null;
        dirty |= D_EMAIL;
    }

    /// The visitor's rating, 1 to 5, or 0 when they haven't rated.
    public int getRating() {
        return rating;
    }

    /// The visitor's comment with their rating, or null.
    public String getRatingComment() {
        return ratingComment;
    }

    /// Records the visitor's rating.
    public void setRating(int stars, String comment) {
        rating = stars;
        ratingComment = comment;
        dirty |= D_RATING;
    }

    /// The persisted extras (context, tags, priority, snooze,
    /// agent seen time) as one JSON object, for a store with one column for
    /// them.
    public String extrasJson() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("context", context);
        m.put("tags", tags);
        if (priority != null) {
            m.put("priority", priority);
        }
        if (snoozedUntil > 0) {
            m.put("snoozedUntil", Long.valueOf(snoozedUntil));
        }
        if (agentSeenAt > 0) {
            m.put("agentSeenAt", Long.valueOf(agentSeenAt));
        }
        if (account != null) {
            m.put("account", account);
        }
        if (emailVerified) {
            m.put("emailVerified", Boolean.TRUE);
        }
        if (closedAt > 0) {
            m.put("closedAt", Long.valueOf(closedAt));
        }
        if (rating > 0) {
            m.put("rating", Integer.valueOf(rating));
            if (ratingComment != null) {
                m.put("ratingComment", ratingComment);
            }
        }
        if (unreadSeq != 0 || readSeq != 0) {
            m.put("unreadSeq", Long.valueOf(unreadSeq));
            m.put("readSeq", Long.valueOf(readSeq));
        }
        if (previewSeq != 0) {
            m.put("previewSeq", Long.valueOf(previewSeq));
        }
        return com.codename1.backend.Json.write(m);
    }

    /// Restores what [#extrasJson] wrote; a damaged value is ignored.
    public void readExtrasJson(String json) {
        if (json == null || json.length() == 0) {
            return;
        }
        Map m;
        try {
            m = com.codename1.backend.Json.parseObject(json);
        } catch (java.io.IOException e) {
            return;
        }
        Object ctx = m.get("context");
        if (ctx instanceof Map) {
            for (Object e : ((Map) ctx).entrySet()) {
                Map.Entry en = (Map.Entry) e;
                if (en.getKey() instanceof String && en.getValue() != null) {
                    putContext((String) en.getKey(), en.getValue().toString());
                }
            }
        }
        Object t = m.get("tags");
        if (t instanceof List) {
            for (Object x : (List) t) {
                if (x instanceof String) {
                    addTag((String) x);
                }
            }
        }
        Object p = m.get("priority");
        setPriority(p instanceof String ? (String) p : null);
        snoozedUntil = m.get("snoozedUntil") instanceof Number
                ? ((Number) m.get("snoozedUntil")).longValue() : 0;
        agentSeenAt = m.get("agentSeenAt") instanceof Number
                ? ((Number) m.get("agentSeenAt")).longValue() : 0;
        account = m.get("account") instanceof String ? (String) m.get("account") : null;
        emailVerified = Boolean.TRUE.equals(m.get("emailVerified")) && email != null;
        rating = m.get("rating") instanceof Number ? ((Number) m.get("rating")).intValue() : 0;
        closedAt = m.get("closedAt") instanceof Number ? ((Number) m.get("closedAt")).longValue() : 0;
        ratingComment = m.get("ratingComment") instanceof String
                ? (String) m.get("ratingComment") : null;
        if (m.get("unreadSeq") instanceof Number && m.get("readSeq") instanceof Number) {
            unreadSeq = ((Number) m.get("unreadSeq")).longValue();
            readSeq = ((Number) m.get("readSeq")).longValue();
        } else {
            // a row written before the watermark: its count is all unread
            unreadSeq = unreadForAgents;
            readSeq = 0;
        }
        previewSeq = m.get("previewSeq") instanceof Number ? ((Number) m.get("previewSeq")).longValue() : 0;
    }
}
