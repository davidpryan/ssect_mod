package coop.campaign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Issue #84: asking the partner for an item seen in their cargo view. A request is only a request:
 * nothing leaves the partner's hold until the partner chooses to send it, with one click in Partner
 * Exchange, through the ordinary gift path ({@link CoopGift#giveCargo}). There is no auto-accept and
 * no way for the asker to take anything.
 *
 * <p><b>On the wire.</b> No message of its own: the requests ride as tagged lines on each side's
 * {@code CARGO_VIEW} picture ({@link CoopPartnerInventory}), so they are whole state, resent on change
 * and every half minute, and a lost copy heals like the rest of the picture.
 * <ul>
 *   <li>{@code R|id|type|itemId|data|quantity}: one of the sender's open requests to the receiver.</li>
 *   <li>{@code A|id|SENT or DECLINED|quantity}: the sender's answer to one of the receiver's requests;
 *       quantity is what was sent (it can be less than asked when the hold had less).</li>
 * </ul>
 * The asker drops a request when it reads the answer; the owner forgets the answer once the asker's
 * picture no longer lists the request. The owner also keeps the answer while the request is listed,
 * so a stale picture can never bring an answered request back: each request is sent at most once.
 *
 * <p>Engine-free and single-threaded (campaign thread only), like the rest of the picture.
 */
public final class CoopPartnerRequests {

    /** At most this many open requests each way. */
    public static final int MAX_OPEN = 20;
    /** At most this many remembered answers. */
    static final int MAX_ANSWERS = 64;

    static final String TAG_REQUEST = "R";
    static final String TAG_ANSWER = "A";

    /** How the owner answered. */
    public enum Outcome { SENT, DECLINED }

    /** One request for an item; the stack's quantity is how much was asked for. */
    public record Request(String id, CoopGift.Stack stack) {
        public Request {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(stack, "stack");
        }
    }

    /** The owner's answer; {@code quantity} is what was sent, 0 for a decline. */
    public record Answer(String id, Outcome outcome, float quantity) {
        public Answer {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    /** Something to tell this player in the feed. */
    public record Notice(Kind kind, Request request, Answer answer) {
        public enum Kind {
            /** The partner asks this player for an item. */
            ASKED,
            /** The partner answered one of this player's requests. */
            ANSWERED
        }
    }

    private final Map<String, Request> outgoing = new LinkedHashMap<>();
    private final Map<String, Request> incoming = new LinkedHashMap<>();
    private final Map<String, Answer> answered = new LinkedHashMap<>();
    /** Ids this side has seen from the partner, so a request is announced once. */
    private final Map<String, Boolean> announced = new LinkedHashMap<>();
    private final List<Notice> notices = new ArrayList<>();
    private long idBase = Long.MIN_VALUE;
    private int nextId;
    /** Bumped on every change to what {@link #lines} writes, so the cargo view sends it at once (fork #75). */
    private int changes;

    /** How many times this side's request and answer lines changed; only its movement means anything. */
    public int changeCount() {
        return changes;
    }

    // ---- the asker -------------------------------------------------------------------------------

    /**
     * Asks the partner for {@code stack}. Returns the request's id, or null when
     * {@link #MAX_OPEN} requests are already open.
     *
     * @param nowMillis used once, to start the ids, so ids from a restarted game do not repeat
     */
    public String ask(CoopGift.Stack stack, long nowMillis) {
        Objects.requireNonNull(stack, "stack");
        if (outgoing.size() >= MAX_OPEN) {
            return null;
        }
        if (idBase == Long.MIN_VALUE) {
            idBase = nowMillis;
        }
        String id = Long.toString(idBase, 36) + "-" + (++nextId);
        float q = CoopPartnerInventory.rounded(stack.quantity());
        CoopGift.Stack asked = new CoopGift.Stack(stack.type(), stack.id(), stack.data(), q > 0f ? q : stack.quantity());
        outgoing.put(id, new Request(id, asked));
        changes++;
        return id;
    }

    /** Takes back one open request; true when it was open. */
    public boolean withdraw(String id) {
        if (outgoing.remove(id) == null) {
            return false;
        }
        changes++;
        return true;
    }

    /** Takes back every open request; returns how many. */
    public int withdrawAll() {
        int n = outgoing.size();
        outgoing.clear();
        if (n > 0) {
            changes++;
        }
        return n;
    }

    /** This player's open requests, oldest first. */
    public List<Request> outgoing() {
        return List.copyOf(outgoing.values());
    }

    // ---- the owner -------------------------------------------------------------------------------

    /** The partner's open requests this player has not answered, oldest first. */
    public List<Request> incoming() {
        return List.copyOf(incoming.values());
    }

    /** One open incoming request, or null when it was answered, withdrawn or never existed. */
    public Request incoming(String id) {
        return id == null ? null : incoming.get(id);
    }

    /**
     * Records this player's answer. Returns false when the request is not open (already answered,
     * or withdrawn), in which case the caller must not send anything.
     */
    public boolean answer(String id, Outcome outcome, float quantitySent) {
        if (id == null || incoming.remove(id) == null) {
            return false;
        }
        answered.put(id, new Answer(id, outcome, outcome == Outcome.SENT ? Math.max(0f, quantitySent) : 0f));
        while (answered.size() > MAX_ANSWERS) {
            answered.remove(answered.keySet().iterator().next());
        }
        changes++;
        return true;
    }

    // ---- the wire --------------------------------------------------------------------------------

    /** This side's request and answer lines, each starting with a newline; "" for none. */
    public String lines() {
        if (outgoing.isEmpty() && answered.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (Request request : outgoing.values()) {
            out.append('\n').append(TAG_REQUEST).append('|').append(CoopDelimited.field(request.id()))
                    .append('|').append(CoopPartnerInventory.stackFields(request.stack()));
        }
        for (Answer answer : answered.values()) {
            out.append('\n').append(TAG_ANSWER).append('|').append(CoopDelimited.field(answer.id()))
                    .append('|').append(answer.outcome().name())
                    .append('|').append(Float.toString(answer.quantity()));
        }
        return out.toString();
    }

    /**
     * Reads the request and answer lines of a partner's picture that already decoded as a hold. A
     * malformed request or answer line is skipped; the rest of the picture still counts.
     */
    public void receive(String body) {
        if (body == null) {
            return;
        }
        Map<String, Request> listed = new LinkedHashMap<>();
        List<Answer> answers = new ArrayList<>();
        String[] lines = body.split("\n", -1);
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (!line.startsWith(TAG_REQUEST + "|") && !line.startsWith(TAG_ANSWER + "|")) {
                continue;
            }
            try {
                List<String> f = CoopDelimited.split(line);
                if (TAG_REQUEST.equals(f.get(0))) {
                    if (listed.size() < MAX_OPEN && !f.get(1).isEmpty()) {
                        listed.put(f.get(1), new Request(f.get(1), CoopPartnerInventory.stackAt(f, 2, 6)));
                    }
                } else if (f.size() == 4 && !f.get(1).isEmpty()) {
                    answers.add(new Answer(f.get(1), Outcome.valueOf(f.get(2).toUpperCase(Locale.ROOT)),
                            Float.parseFloat(f.get(3))));
                }
            } catch (RuntimeException ex) {
                // one bad line costs exactly itself
            }
        }
        // Answers to this player's requests.
        for (Answer answer : answers) {
            Request mine = outgoing.remove(answer.id());
            if (mine != null) {
                notices.add(new Notice(Notice.Kind.ANSWERED, mine, answer));
            }
        }
        // The partner's open requests: what is listed and not yet answered here.
        incoming.clear();
        for (Request request : listed.values()) {
            if (answered.containsKey(request.id())) {
                continue;
            }
            incoming.put(request.id(), request);
            if (announced.put(request.id(), Boolean.TRUE) == null) {
                notices.add(new Notice(Notice.Kind.ASKED, request, null));
            }
        }
        while (announced.size() > MAX_ANSWERS * 2) {
            announced.remove(announced.keySet().iterator().next());
        }
        // An answer the partner has read (its request is no longer listed) is done with.
        answered.keySet().removeIf(id -> !listed.containsKey(id));
    }

    /** What to tell this player since the last call, oldest first. */
    public List<Notice> drainNotices() {
        if (notices.isEmpty()) {
            return List.of();
        }
        List<Notice> out = List.copyOf(notices);
        notices.clear();
        return out;
    }

    /**
     * A session edge. This player's requests and answers belong to the last session and go;
     * the partner's requests stay only when they came in this session's own picture.
     */
    void newSession(boolean keepIncoming) {
        outgoing.clear();
        answered.clear();
        notices.clear();
        if (!keepIncoming) {
            incoming.clear();
            announced.clear();
        }
    }

    // ---- words ------------------------------------------------------------------------------------

    /** What to send for a request: the asked quantity, cut to what the hold has; 0 when none. */
    public static float sendable(Request request, float inHold) {
        if (request == null || !(inHold > 0f)) {
            return 0f;
        }
        float q = Math.min(request.stack().quantity(), inHold);
        float whole = (float) Math.floor(q);
        return whole >= 1f ? whole : q;
    }
}
