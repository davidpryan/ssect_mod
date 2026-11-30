package coop.campaign;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import coop.config.CoopOptionsRegistry;

/**
 * Archon track: what one commander of the shared faction learns, the other knows too. Six rules,
 * each its own host policy under Archon mode, ride one whole-state message, {@code KNOWLEDGE_SET}:
 *
 * <ul>
 *   <li>{@code coop.sharedAbilities}: the campaign abilities either player has learned (Transverse
 *   Jump from the Galatia Academy story, Reverse Polarity and Generate Slipsurge from hyperspace
 *   topography, any a mod grants). The partner learns every one it lacks. Never removed.</li>
 *   <li>{@code coop.sharedMapKnowledge}: the star systems either player has entered, and the
 *   derelicts, caches, probes and stations either has discovered. The partner's map shows them; no
 *   discovery experience is paid twice (the discoverer's experience is already shared).</li>
 *   <li>{@code coop.sharedTopography}: one hyperspace topography bar. Every reading either player
 *   takes is added to the other's bar. A partner's readings never finish the bar on this side: the
 *   player whose own reading fills it gets the Topographic Data, and the other side then restarts
 *   from the same place.</li>
 *   <li>{@code coop.sharedFactionIdentity}: the player faction's name, flag, logo, ship and person
 *   name prefixes and secondary colour, as set in the faction screen. Latest edit wins.</li>
 *   <li>{@code coop.sharedFleetDoctrine}: the doctrine screen's fleet composition, quality, ship
 *   size and aggression for the player faction's own fleets. Latest edit wins.</li>
 *   <li>{@code coop.sharedContacts}: developed contacts. A contact either player develops becomes a
 *   contact of the other, at the same market, with its contact types and its relationship (the
 *   guest takes the host's relationship). Priority and suspension stay each player's own.</li>
 * </ul>
 *
 * <p><b>Why one whole-state message.</b> Every part is a value that only grows (sets, a counter) or
 * a register with a version, so the state merges the same way however often it arrives, in
 * whatever order. Each side sends its whole state when it changes and every
 * {@link #RESEND_MILLIS} anyway, and on every session start or resume; a lost copy costs nothing
 * but the wait for the next one. The receiver never echoes: what it learns changes its own state,
 * and the partner finds nothing new in it.
 *
 * <p><b>Latest edit wins</b>, for the two registers: a local edit is noticed by comparing the
 * engine's value with the last one this side saw (kept in the save, so an edit made between
 * sessions still counts), and takes a version one above the highest either side has used. A
 * received register with a higher version is adopted; at equal versions the host's value is the one
 * both keep, which is also what a first session does (both at version 0).
 *
 * <p>Engine-free: everything the game holds goes through {@link Engine}, so the merge rules are
 * unit-tested without a sector. {@link CoopSharedKnowledgeLive} is the one implementation that
 * talks to {@code Global}.
 */
public final class CoopSharedKnowledge {

    /** Format tag on the first line of every body. */
    public static final String HEADER = "KS1";
    /** How often the local state is read. */
    public static final long POLL_MILLIS = 2_000L;
    /** An unchanged state is still sent this often, so a lost copy heals on its own. */
    public static final long RESEND_MILLIS = 30_000L;

    /** The body of a side that knows nothing yet; never sent. */
    static final String EMPTY_BODY = State.EMPTY.encode();

    /** The six rules, in the order the options page lists them. */
    public static final List<String> RULES = List.of(
            CoopOptionsRegistry.SHARED_ABILITIES,
            CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE,
            CoopOptionsRegistry.SHARED_TOPOGRAPHY,
            CoopOptionsRegistry.SHARED_FACTION_IDENTITY,
            CoopOptionsRegistry.SHARED_FLEET_DOCTRINE,
            CoopOptionsRegistry.SHARED_CONTACTS);

    /** Prefix of every campaign ability this mod grants itself on each load; never shared. */
    public static final String COOP_ABILITY_PREFIX = "coop_";

    // ---- save keys (sector persistent data) ------------------------------------------------------

    /** This side's own topography readings so far, as one running total. */
    static final String TOPO_OWN = "coop.sharedTopography.own";
    /** Times this side's own reading filled the bar. */
    static final String TOPO_CYCLES = "coop.sharedTopography.cycles";
    /** The partner's running total this side has already added. */
    static final String TOPO_PARTNER_OWN = "coop.sharedTopography.partnerOwn";
    /** The partner's bar fills this side has already followed. */
    static final String TOPO_PARTNER_CYCLES = "coop.sharedTopography.partnerCycles";
    /** The bar as this side last read it, so readings taken between sessions still count. */
    static final String TOPO_SEEN = "coop.sharedTopography.seen";
    static final String IDENTITY_VERSION = "coop.sharedFactionIdentity.version";
    static final String IDENTITY_SEEN = "coop.sharedFactionIdentity.seen";
    static final String DOCTRINE_VERSION = "coop.sharedFleetDoctrine.version";
    static final String DOCTRINE_SEEN = "coop.sharedFleetDoctrine.seen";
    /** #117: the contacts developed here at the last poll, to notice one removed or lost. */
    static final String CONTACTS_SEEN = "coop.sharedContacts.seen";
    /**
     * #117: contacts removed or lost here that the partner may still hold. Each one travels as an
     * {@code X} line and stops the partner's copy from adding it back, until a state from the
     * partner no longer lists it (the partner has ended its copy); then it is settled and leaves.
     */
    static final String CONTACTS_DROPPED = "coop.sharedContacts.dropped";

    // ---- the state -------------------------------------------------------------------------------

    /**
     * One side's topography: {@code own} is every reading it took itself (a running total that only
     * grows), {@code cycles} how often its own reading filled the bar, {@code progress} the bar now.
     */
    public record Topography(long own, int cycles, int progress) {
    }

    /** The player faction's look, as the faction screen sets it. Empty strings for "not set". */
    public record Identity(String displayName, String displayNameWithArticle, String isOrAre,
                           String shipNamePrefix, String personNamePrefixAOrAn, String logo,
                           String crest, String secondaryColor, int secondarySegments, String descId) {
        public Identity {
            displayName = text(displayName);
            displayNameWithArticle = text(displayNameWithArticle);
            isOrAre = text(isOrAre);
            shipNamePrefix = text(shipNamePrefix);
            personNamePrefixAOrAn = text(personNamePrefixAOrAn);
            logo = text(logo);
            crest = text(crest);
            secondaryColor = text(secondaryColor);
            descId = text(descId);
        }

        List<String> fields() {
            return List.of(displayName, displayNameWithArticle, isOrAre, shipNamePrefix,
                    personNamePrefixAOrAn, logo, crest, secondaryColor,
                    Integer.toString(secondarySegments), descId);
        }

        static Identity of(List<String> f, int at) {
            return new Identity(f.get(at), f.get(at + 1), f.get(at + 2), f.get(at + 3), f.get(at + 4),
                    f.get(at + 5), f.get(at + 6), f.get(at + 7), Integer.parseInt(f.get(at + 8).trim()),
                    f.get(at + 9));
        }

        static final int FIELD_COUNT = 10;
    }

    /** The doctrine screen's numbers for the player faction's own fleets. */
    public record Doctrine(int warships, int carriers, int phaseShips, int officerQuality,
                           int shipQuality, int numShips, int shipSize, int aggression) {
        List<String> fields() {
            return List.of(Integer.toString(warships), Integer.toString(carriers),
                    Integer.toString(phaseShips), Integer.toString(officerQuality),
                    Integer.toString(shipQuality), Integer.toString(numShips),
                    Integer.toString(shipSize), Integer.toString(aggression));
        }

        static Doctrine of(List<String> f, int at) {
            int[] v = new int[FIELD_COUNT];
            for (int i = 0; i < FIELD_COUNT; i++) {
                v[i] = Integer.parseInt(f.get(at + i).trim());
            }
            return new Doctrine(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7]);
        }

        static final int FIELD_COUNT = 8;
    }

    /**
     * One developed contact, with enough of the person to make them on an engine that has never met
     * them: person ids of mission givers are minted per engine, so the partner may not have this one.
     */
    public record Contact(String personId, String marketId, String firstName, String lastName,
                          String gender, String portrait, String factionId, String rankId,
                          String postId, String importance, String tags, float rel) {
        /** A contact with no tags and no known relationship (an older sender's line). */
        public Contact(String personId, String marketId, String firstName, String lastName,
                       String gender, String portrait, String factionId, String rankId,
                       String postId, String importance) {
            this(personId, marketId, firstName, lastName, gender, portrait, factionId, rankId, postId,
                    importance, "", Float.NaN);
        }

        public Contact {
            personId = text(personId);
            marketId = text(marketId);
            firstName = text(firstName);
            lastName = text(lastName);
            gender = text(gender);
            portrait = text(portrait);
            factionId = text(factionId);
            rankId = text(rankId);
            postId = text(postId);
            importance = text(importance);
            tags = text(tags);
            rel = Float.isFinite(rel) ? Math.max(-1f, Math.min(1f, rel)) : Float.NaN;
        }

        /** Whether the sender said what the relationship is; an older build's line does not. */
        public boolean hasRel() {
            return !Float.isNaN(rel);
        }

        /** The person's tags, in the order sent (sorted by the sender). */
        public List<String> tagList() {
            List<String> out = new ArrayList<>();
            for (String tag : tags.split(",")) {
                if (!tag.isBlank()) {
                    out.add(tag.trim());
                }
            }
            return out;
        }

        /** Tags in the wire form: sorted, comma-joined, with no empty or comma-bearing tag. */
        public static String joinTags(java.util.Collection<String> tags) {
            if (tags == null || tags.isEmpty()) {
                return "";
            }
            TreeSet<String> sorted = new TreeSet<>();
            for (String tag : tags) {
                if (tag != null && !tag.isBlank() && tag.indexOf(',') < 0) {
                    sorted.add(tag.trim());
                }
            }
            return String.join(",", sorted);
        }

        /** The same contact with the relationship rounded the way it travels, for comparisons. */
        static float wireRel(float rel) {
            return Float.isNaN(rel) ? Float.NaN : Math.round(rel * 1000f) / 1000f;
        }

        /** The name as the feed line says it. */
        public String displayName() {
            String name = (firstName + " " + lastName).trim();
            return name.isEmpty() ? "a contact" : name;
        }

        List<String> fields() {
            return List.of(personId, marketId, firstName, lastName, gender, portrait, factionId,
                    rankId, postId, importance, tags, hasRel() ? Float.toString(wireRel(rel)) : "");
        }

        /** Fields every build sends; {@code tags} and {@code rel} follow them since #7. */
        static final int FIELD_COUNT = 10;
    }

    /** A register value with the version of the edit that made it. */
    public record Versioned<T>(long version, T value) {
    }

    /**
     * One side's whole shared state. A part is absent (empty, or null) when its rule is not in force
     * on the sender, and the receiver then has nothing to merge for it.
     */
    public record State(Set<String> abilities, Set<String> systems, Map<String, String> discovered,
                        Topography topography, Versioned<Identity> identity,
                        Versioned<Doctrine> doctrine, Map<String, Contact> contacts,
                        Set<String> droppedContacts) {
        /** A state with no dropped contacts (#117), the shape every caller before it built. */
        public State(Set<String> abilities, Set<String> systems, Map<String, String> discovered,
                     Topography topography, Versioned<Identity> identity,
                     Versioned<Doctrine> doctrine, Map<String, Contact> contacts) {
            this(abilities, systems, discovered, topography, identity, doctrine, contacts, null);
        }

        public State {
            droppedContacts = Collections.unmodifiableSet(
                    new TreeSet<>(droppedContacts == null ? Set.of() : droppedContacts));
            abilities = Collections.unmodifiableSet(new TreeSet<>(abilities == null ? Set.of() : abilities));
            systems = Collections.unmodifiableSet(new TreeSet<>(systems == null ? Set.of() : systems));
            discovered = Collections.unmodifiableMap(new TreeMap<>(discovered == null ? Map.of() : discovered));
            contacts = Collections.unmodifiableMap(new TreeMap<>(contacts == null ? Map.of() : contacts));
        }

        public static final State EMPTY = new State(null, null, null, null, null, null, null);

        /** The {@code KS1} body: one record per line, fields {@code |}-separated and escaped. */
        public String encode() {
            StringBuilder out = new StringBuilder(64 + 40 * (abilities.size() + systems.size()
                    + discovered.size()) + 120 * contacts.size());
            out.append(HEADER);
            for (String id : abilities) {
                line(out, "A", List.of(id));
            }
            for (String id : systems) {
                line(out, "S", List.of(id));
            }
            for (Map.Entry<String, String> entry : discovered.entrySet()) {
                line(out, "D", List.of(entry.getKey(), entry.getValue()));
            }
            if (topography != null) {
                line(out, "T", List.of(Long.toString(topography.own()), Integer.toString(topography.cycles()),
                        Integer.toString(topography.progress())));
            }
            if (identity != null && identity.value() != null) {
                List<String> fields = new ArrayList<>();
                fields.add(Long.toString(identity.version()));
                fields.addAll(identity.value().fields());
                line(out, "F", fields);
            }
            if (doctrine != null && doctrine.value() != null) {
                List<String> fields = new ArrayList<>();
                fields.add(Long.toString(doctrine.version()));
                fields.addAll(doctrine.value().fields());
                line(out, "R", fields);
            }
            for (Contact contact : contacts.values()) {
                line(out, "C", contact.fields());
            }
            for (String id : droppedContacts) {
                line(out, "X", List.of(id));
            }
            return out.toString();
        }

        /**
         * Reads a body back. Lines this build does not know, and lines it cannot parse, are skipped
         * one by one, so a newer partner's extra parts or one bad record never cost the rest.
         *
         * @throws IllegalArgumentException when the body is not a {@code KS1} body at all
         */
        public static State decode(String body) {
            if (body == null || body.isEmpty()) {
                throw new IllegalArgumentException("empty knowledge body");
            }
            String[] lines = body.split("\n", -1);
            if (!HEADER.equals(lines[0].trim())) {
                throw new IllegalArgumentException("not a " + HEADER + " body");
            }
            Set<String> abilities = new LinkedHashSet<>();
            Set<String> systems = new LinkedHashSet<>();
            Map<String, String> discovered = new LinkedHashMap<>();
            Topography topography = null;
            Versioned<Identity> identity = null;
            Versioned<Doctrine> doctrine = null;
            Map<String, Contact> contacts = new LinkedHashMap<>();
            Set<String> dropped = new LinkedHashSet<>();
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i];
                if (line.isEmpty()) {
                    continue;
                }
                try {
                    List<String> f = CoopDelimited.split(line);
                    switch (f.get(0)) {
                        case "A" -> addId(abilities, f.get(1));
                        case "X" -> addId(dropped, f.get(1));
                        case "S" -> addId(systems, f.get(1));
                        case "D" -> {
                            if (!f.get(1).isEmpty()) {
                                discovered.put(f.get(1), f.get(2));
                            }
                        }
                        case "T" -> topography = new Topography(Long.parseLong(f.get(1).trim()),
                                Integer.parseInt(f.get(2).trim()), Integer.parseInt(f.get(3).trim()));
                        case "F" -> {
                            if (f.size() >= 2 + Identity.FIELD_COUNT) {
                                identity = new Versioned<>(Long.parseLong(f.get(1).trim()), Identity.of(f, 2));
                            }
                        }
                        case "R" -> {
                            if (f.size() >= 2 + Doctrine.FIELD_COUNT) {
                                doctrine = new Versioned<>(Long.parseLong(f.get(1).trim()), Doctrine.of(f, 2));
                            }
                        }
                        case "C" -> {
                            if (f.size() >= 1 + Contact.FIELD_COUNT && !f.get(1).isEmpty() && !f.get(2).isEmpty()) {
                                String tags = f.size() > 11 ? f.get(11) : "";
                                float rel = Float.NaN;
                                if (f.size() > 12 && !f.get(12).isBlank()) {
                                    try {
                                        rel = Float.parseFloat(f.get(12).trim());
                                    } catch (NumberFormatException ex) {
                                        rel = Float.NaN;
                                    }
                                }
                                contacts.put(f.get(1), new Contact(f.get(1), f.get(2), f.get(3), f.get(4),
                                        f.get(5), f.get(6), f.get(7), f.get(8), f.get(9), f.get(10), tags, rel));
                            }
                        }
                        default -> {
                            // A part a newer build sends; nothing here to merge it into.
                        }
                    }
                } catch (RuntimeException ex) {
                    // One malformed record; the rest of the body still counts.
                }
            }
            return new State(abilities, systems, discovered, topography, identity, doctrine, contacts,
                    dropped);
        }

        private static void addId(Set<String> into, String id) {
            if (id != null && !id.isBlank()) {
                into.add(id);
            }
        }

        private static void line(StringBuilder out, String tag, List<String> fields) {
            out.append('\n').append(tag);
            for (String field : fields) {
                out.append('|').append(CoopDelimited.field(field));
            }
        }
    }

    // ---- the engine seam ------------------------------------------------------------------------

    /** Everything the rules read from or write to the game. */
    public interface Engine {

        /** Whether a rule is in force here: Archon mode and its own switch. */
        boolean ruleOn(String key);

        /** Whether this side is the host, which wins a tie between two edits. */
        boolean isHost();

        /** Abilities the local character has learned, without this mod's own {@code coop_} ones. */
        Set<String> learnedAbilities();

        /**
         * Teaches the local character an ability the way vanilla's {@code AddAbility} does, onto a
         * free ability-bar slot.
         *
         * @return the ability's name for the feed, or null when it was not learned (unknown here, or
         *         already known)
         */
        String learnAbility(String abilityId);

        /** Ids of the star systems the local player has entered. */
        Set<String> enteredSystems();

        /** Marks a star system entered; false when it is unknown here or already entered. */
        boolean markSystemEntered(String systemId);

        /**
         * The local discoveries: entity id to custom entity type, for every entity whose type is
         * discoverable and which is no longer waiting to be discovered here.
         */
        Map<String, String> discoveredEntities();

        /**
         * Discovers an entity without the discovery experience: false unless this engine has an
         * entity with that id and type that is still waiting to be discovered.
         */
        boolean markDiscovered(String entityId, String customEntityType);

        /** The local topography bar, or -1 when this engine has no topography event yet. */
        int topographyProgress();

        /** The bar's top: reaching it hands out Topographic Data and restarts the bar. */
        int topographyMax();

        /**
         * Sets the local bar, creating the topography event if it does not exist, through vanilla's
         * own {@code setProgress} so each stage reached gives its reward here.
         *
         * @return the bar after the write
         */
        int writeTopographyProgress(int progress);

        /** The player faction's look, or null when it cannot be read. */
        Identity identity();

        void applyIdentity(Identity identity);

        /** The player faction's doctrine numbers, or null when they cannot be read. */
        Doctrine doctrine();

        void applyDoctrine(Doctrine doctrine);

        /**
         * The local developed contacts (not potential, not lost), keyed by the id both games use for
         * the person: the partner's id for a copy matched by name, else the person's own (#7).
         */
        Map<String, Contact> developedContacts();

        /**
         * Makes the partner's contact a local one: the person (made here if this engine never met
         * them) at the same market, developed, or suspended when it would go over the local limit.
         *
         * @return true when a contact was added or a potential one developed
         */
        boolean addContact(Contact contact);

        /**
         * Brings a contact both games hold in line with the partner's (#7): adds {@code addTags} to
         * the person and, unless {@code rel} is NaN, sets the relationship to it.
         *
         * @param personId the id the contact is listed under in {@link #developedContacts()}
         */
        void updateContact(String personId, List<String> addTags, float rel);

        /**
         * #117: ends this game's copy of a contact the partner removed or lost, quietly, as the intel
         * screen's Remove button does.
         *
         * @param personId the id the contact is listed under in {@link #developedContacts()}
         * @return true when a developed contact was ended
         */
        default boolean dropContact(String personId) {
            return false;
        }

        /** A value from the save's persistent data, or null. */
        String stored(String key);

        void store(String key, String value);

        /** One line in the local player's campaign feed. */
        void notice(String line);
    }

    /** What one received state changed here; for the log line and the tests. */
    public record Applied(List<String> abilities, int systems, int discovered, int topographyGain,
                          boolean topographyRestarted, boolean identity, boolean doctrine,
                          List<String> contacts) {
        public boolean any() {
            return !abilities.isEmpty() || systems > 0 || discovered > 0 || topographyGain > 0
                    || topographyRestarted || identity || doctrine || !contacts.isEmpty();
        }

        public String summary() {
            return "abilities=" + abilities.size() + " systems=" + systems + " discovered=" + discovered
                    + " topography=+" + topographyGain + (topographyRestarted ? " (restarted)" : "")
                    + " identity=" + identity + " doctrine=" + doctrine + " contacts=" + contacts.size();
        }

    }

    // ---- the rules ------------------------------------------------------------------------------

    private final Engine engine;

    private long lastPollAt = Long.MIN_VALUE;
    private long lastSentAt = Long.MIN_VALUE;
    private String lastSentBody;
    private String sessionId;
    private boolean rearmed = true;
    /** Highest register versions the partner has sent this load. */
    private long partnerIdentityVersion;
    private long partnerDoctrineVersion;
    /** The last state the partner sent, for the bridge. */
    private State lastReceived;

    public CoopSharedKnowledge(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /** The next poll sends the whole state whatever it holds: a session started or resumed. */
    public void rearm() {
        rearmed = true;
        lastPollAt = Long.MIN_VALUE;
    }

    /** Whether any of the six rules is in force; when none is there is nothing to send. */
    public boolean anyRuleOn() {
        for (String key : RULES) {
            if (engine.ruleOn(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * One poll, throttled to {@link #POLL_MILLIS}: reads the local state, notes local edits and
     * readings, and returns the body to send, or null when there is nothing to send yet.
     *
     * @param sessionId the live session; a new id sends the whole state at once
     */
    public String tick(long nowMillis, String sessionId) {
        if (!Objects.equals(this.sessionId, sessionId)) {
            this.sessionId = sessionId;
            rearm();
        }
        if (lastPollAt != Long.MIN_VALUE && nowMillis - lastPollAt < POLL_MILLIS) {
            return null;
        }
        lastPollAt = nowMillis;
        if (!anyRuleOn()) {
            return null;
        }
        String body = localState().encode();
        if (body.equals(EMPTY_BODY)) {
            // Nothing known yet (no sector, or every part empty): the partner has nothing to merge.
            // The rearm stays pending so the first real state goes out at once.
            return null;
        }
        boolean due = rearmed || !body.equals(lastSentBody)
                || lastSentAt == Long.MIN_VALUE || nowMillis - lastSentAt >= RESEND_MILLIS;
        if (!due) {
            return null;
        }
        rearmed = false;
        lastSentBody = body;
        lastSentAt = nowMillis;
        return body;
    }

    /** The local state as it would be sent now, noting any local edit or reading on the way. */
    public State localState() {
        Set<String> abilities = engine.ruleOn(CoopOptionsRegistry.SHARED_ABILITIES)
                ? withoutCoopAbilities(engine.learnedAbilities()) : Set.of();
        boolean map = engine.ruleOn(CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE);
        Set<String> systems = map ? engine.enteredSystems() : Set.of();
        Map<String, String> discovered = map ? engine.discoveredEntities() : Map.of();
        Topography topography = engine.ruleOn(CoopOptionsRegistry.SHARED_TOPOGRAPHY) ? noteTopography() : null;
        Versioned<Identity> identity = engine.ruleOn(CoopOptionsRegistry.SHARED_FACTION_IDENTITY)
                ? noteIdentity() : null;
        Versioned<Doctrine> doctrine = engine.ruleOn(CoopOptionsRegistry.SHARED_FLEET_DOCTRINE)
                ? noteDoctrine() : null;
        boolean shareContacts = engine.ruleOn(CoopOptionsRegistry.SHARED_CONTACTS);
        Map<String, Contact> contacts = shareContacts ? engine.developedContacts() : Map.of();
        Set<String> dropped = shareContacts ? noteDroppedContacts(contacts.keySet()) : Set.of();
        return new State(abilities, systems, discovered, topography, identity, doctrine, contacts, dropped);
    }

    /**
     * #117: a contact developed here at the last poll and not now was removed or lost here; it joins
     * the dropped list. One developed again (a new mission) leaves it. Both lists are saved, so a
     * removal made while the partner was away still counts.
     */
    private Set<String> noteDroppedContacts(Set<String> developedNow) {
        String seenText = engine.stored(CONTACTS_SEEN);
        Set<String> dropped = readIds(engine.stored(CONTACTS_DROPPED));
        boolean changed = false;
        if (seenText != null) {
            for (String id : readIds(seenText)) {
                if (!developedNow.contains(id) && dropped.add(id)) {
                    changed = true;
                }
            }
        }
        if (dropped.removeAll(developedNow)) {
            changed = true;
        }
        String nowText = writeIds(developedNow);
        if (!nowText.equals(seenText)) {
            engine.store(CONTACTS_SEEN, nowText);
        }
        if (changed) {
            engine.store(CONTACTS_DROPPED, writeIds(dropped));
        }
        return dropped;
    }

    static Set<String> readIds(String text) {
        Set<String> ids = new TreeSet<>();
        if (text == null || text.isEmpty()) {
            return ids;
        }
        for (String id : CoopDelimited.split(text)) {
            if (id != null && !id.isBlank()) {
                ids.add(id);
            }
        }
        return ids;
    }

    static String writeIds(Set<String> ids) {
        StringBuilder out = new StringBuilder();
        for (String id : new TreeSet<>(ids)) {
            if (out.length() > 0) {
                out.append('|');
            }
            out.append(CoopDelimited.field(id));
        }
        return out.toString();
    }

    /** Merges the partner's state into this engine. */
    public Applied receive(String body) {
        State partner = State.decode(body);
        lastReceived = partner;
        List<String> abilities = new ArrayList<>();
        int systems = 0;
        int discovered = 0;
        int topographyGain = 0;
        boolean restarted = false;
        boolean identity = false;
        boolean doctrine = false;
        List<String> contacts = new ArrayList<>();

        if (engine.ruleOn(CoopOptionsRegistry.SHARED_ABILITIES) && !partner.abilities().isEmpty()) {
            Set<String> known = engine.learnedAbilities();
            for (String id : withoutCoopAbilities(partner.abilities())) {
                if (!known.contains(id)) {
                    String name = engine.learnAbility(id);
                    if (name != null) {
                        abilities.add(name);
                    }
                }
            }
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE)) {
            if (!partner.systems().isEmpty()) {
                Set<String> entered = engine.enteredSystems();
                for (String id : partner.systems()) {
                    if (!entered.contains(id) && engine.markSystemEntered(id)) {
                        systems++;
                    }
                }
            }
            if (!partner.discovered().isEmpty()) {
                Map<String, String> mine = engine.discoveredEntities();
                for (Map.Entry<String, String> entry : partner.discovered().entrySet()) {
                    if (!mine.containsKey(entry.getKey())
                            && engine.markDiscovered(entry.getKey(), entry.getValue())) {
                        discovered++;
                    }
                }
            }
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_TOPOGRAPHY) && partner.topography() != null) {
            int[] result = mergeTopography(partner.topography());
            topographyGain = result[0];
            restarted = result[1] != 0;
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_FACTION_IDENTITY) && partner.identity() != null) {
            identity = mergeIdentity(partner.identity());
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_FLEET_DOCTRINE) && partner.doctrine() != null) {
            doctrine = mergeDoctrine(partner.doctrine());
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_CONTACTS)) {
            Map<String, Contact> mine = engine.developedContacts();
            Set<String> droppedHere = settleDroppedContacts(partner);
            for (String id : partner.droppedContacts()) {
                if (mine.containsKey(id)) {
                    engine.dropContact(id);
                }
            }
            for (Contact contact : partner.contacts().values()) {
                if (droppedHere.contains(contact.personId())
                        || partner.droppedContacts().contains(contact.personId())) {
                    continue;
                }
                Contact local = mine.get(contact.personId());
                if (local == null) {
                    if (engine.addContact(contact)) {
                        contacts.add(contact.displayName());
                    }
                } else {
                    updateContact(local, contact);
                }
            }
        }
        Applied applied = new Applied(List.copyOf(abilities), systems, discovered, topographyGain,
                restarted, identity, doctrine, List.copyOf(contacts));
        for (String line : feedLines(applied)) {
            engine.notice(line);
        }
        return applied;
    }

    /**
     * #117: the contacts dropped here that the partner's state still lists, which stay dropped; a
     * dropped one the partner no longer lists has been ended there and is settled.
     */
    private Set<String> settleDroppedContacts(State partner) {
        Set<String> dropped = readIds(engine.stored(CONTACTS_DROPPED));
        if (dropped.isEmpty()) {
            return dropped;
        }
        if (dropped.retainAll(partner.contacts().keySet())) {
            engine.store(CONTACTS_DROPPED, writeIds(dropped));
        }
        return dropped;
    }

    /**
     * A contact both games hold (#7): the contact types either game gave the person are added here
     * (a union, never removed), and the guest takes the host's relationship, because the host is
     * the authority for person reputation ({@code REP_DELTA}) and a delta sent before this game had
     * the person was lost.
     */
    private void updateContact(Contact local, Contact partner) {
        List<String> missing = new ArrayList<>();
        Set<String> have = new LinkedHashSet<>(local.tagList());
        for (String tag : partner.tagList()) {
            if (!have.contains(tag)) {
                missing.add(tag);
            }
        }
        boolean takeRel = !engine.isHost() && partner.hasRel()
                && (!local.hasRel() || Math.abs(Contact.wireRel(local.rel()) - Contact.wireRel(partner.rel())) > 0.0005f);
        if (missing.isEmpty() && !takeRel) {
            return;
        }
        engine.updateContact(partner.personId(), missing, takeRel ? partner.rel() : Float.NaN);
    }

    /** The partner's last state, or null before the first one this load; for the bridge. */
    public State lastReceived() {
        return lastReceived;
    }

    /**
     * This side's value for the periodic state check ({@link CoopStateDigest.Domain#KNOWLEDGE}): a
     * hash of the parts that end the same on both games once each has merged the other's state, the
     * learned abilities, the entered star systems, and the faction's look and doctrine. Discoveries,
     * contacts and the topography bar are left out: a discovery or a contact can rightly exist on
     * one game only, and the bar is each player's own by design. Read straight from the engine, with
     * none of {@link #localState}'s bookkeeping. Empty when none of those four rules is in force.
     */
    public String checkDigest() {
        Map<String, String> lines = new TreeMap<>();
        boolean any = false;
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_ABILITIES)) {
            any = true;
            for (String id : withoutCoopAbilities(engine.learnedAbilities())) {
                lines.put("A:" + id, "");
            }
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_MAP_KNOWLEDGE)) {
            any = true;
            for (String id : engine.enteredSystems()) {
                if (id != null && !id.isBlank()) {
                    lines.put("S:" + id, "");
                }
            }
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_FACTION_IDENTITY)) {
            any = true;
            Identity identity = engine.identity();
            lines.put("F", identity == null ? "?" : encodeFields(identity.fields()));
        }
        if (engine.ruleOn(CoopOptionsRegistry.SHARED_FLEET_DOCTRINE)) {
            any = true;
            Doctrine doctrine = engine.doctrine();
            lines.put("R", doctrine == null ? "?" : encodeFields(doctrine.fields()));
        }
        return any ? CoopStateDigest.hashLines(lines) : "";
    }

    // ---- topography -----------------------------------------------------------------------------

    /**
     * Counts this side's own readings since the bar was last read: a rise is a reading, a fall is
     * the bar filling and restarting (only vanilla's Topographic Data reset lowers it), which counts
     * the climb to the top and one fill. The first read of a campaign counts the bar it finds, so a
     * campaign that had readings before the rule existed shares them once.
     */
    private Topography noteTopography() {
        int progress = engine.topographyProgress();
        long own = storedLong(TOPO_OWN);
        int cycles = (int) storedLong(TOPO_CYCLES);
        if (progress < 0) {
            // No survey on this side yet: nothing to count, and nothing to send until there is.
            return own == 0 && cycles == 0 ? null : new Topography(own, cycles, 0);
        }
        String seenText = engine.stored(TOPO_SEEN);
        int current = progress;
        if (seenText == null) {
            own += current;
        } else {
            int seen = (int) parseLong(seenText);
            if (current > seen) {
                own += current - seen;
            } else if (current < seen) {
                own += Math.max(0, engine.topographyMax() - seen);
                cycles++;
            }
        }
        store(TOPO_OWN, own);
        store(TOPO_CYCLES, cycles);
        store(TOPO_SEEN, current);
        return new Topography(own, cycles, current);
    }

    /**
     * @return {gain added to the bar here, 1 when the bar restarted after the partner filled it}
     */
    private int[] mergeTopography(Topography partner) {
        // Bring this side's own count up to date first, so a reading taken since the last poll is
        // counted as this side's before the partner's are added on top of it.
        noteTopography();
        long partnerOwnApplied = storedLong(TOPO_PARTNER_OWN);
        long partnerCyclesApplied = storedLong(TOPO_PARTNER_CYCLES);
        int before = Math.max(engine.topographyProgress(), 0);
        if (partner.cycles() < partnerCyclesApplied || partner.own() < partnerOwnApplied) {
            // The partner's running totals went back: they loaded an older save. Take their totals
            // as the new starting point and add nothing now, so the readings they take from here on
            // count again instead of waiting until they pass the high-water mark of the later save.
            store(TOPO_PARTNER_CYCLES, partner.cycles());
            store(TOPO_PARTNER_OWN, partner.own());
            return new int[] {0, 0};
        }
        if (partner.cycles() > partnerCyclesApplied) {
            // The partner's own reading filled the bar: they got the Topographic Data and their bar
            // restarted. Restart from the same place; everything both sides have shared so far is
            // already in their bar.
            int after = engine.writeTopographyProgress(Math.max(0, partner.progress()));
            store(TOPO_PARTNER_CYCLES, partner.cycles());
            store(TOPO_PARTNER_OWN, Math.max(partnerOwnApplied, partner.own()));
            store(TOPO_SEEN, Math.max(after, 0));
            return new int[] {0, 1};
        }
        if (partner.own() <= partnerOwnApplied) {
            return new int[] {0, 0};
        }
        long gap = partner.own() - partnerOwnApplied;
        // Never fill the bar from the partner's readings: the Topographic Data goes to the player
        // whose own reading fills it, once per bar, and this side then restarts with them.
        int cap = Math.max(0, engine.topographyMax() - 1);
        int target = (int) Math.min(cap, before + gap);
        int after = before;
        if (target > before) {
            after = engine.writeTopographyProgress(target);
        }
        store(TOPO_PARTNER_OWN, partner.own());
        store(TOPO_SEEN, Math.max(after, 0));
        return new int[] {Math.max(0, after - before), 0};
    }

    // ---- the two registers ----------------------------------------------------------------------

    private Versioned<Identity> noteIdentity() {
        Identity current = engine.identity();
        if (current == null) {
            return null;
        }
        long version = noteEdit(IDENTITY_VERSION, IDENTITY_SEEN, encodeFields(current.fields()),
                partnerIdentityVersion);
        return new Versioned<>(version, current);
    }

    private Versioned<Doctrine> noteDoctrine() {
        Doctrine current = engine.doctrine();
        if (current == null) {
            return null;
        }
        long version = noteEdit(DOCTRINE_VERSION, DOCTRINE_SEEN, encodeFields(current.fields()),
                partnerDoctrineVersion);
        return new Versioned<>(version, current);
    }

    /**
     * A value that differs from the one this side last saw is a local edit and takes a version above
     * both sides' highest. The first read of a campaign is not an edit: it only records what it saw.
     */
    private long noteEdit(String versionKey, String seenKey, String currentText, long partnerVersion) {
        long version = storedLong(versionKey);
        String seen = engine.stored(seenKey);
        if (seen != null && !seen.equals(currentText)) {
            version = Math.max(version, partnerVersion) + 1;
            store(versionKey, version);
        }
        if (seen == null || !seen.equals(currentText)) {
            engine.store(seenKey, currentText);
        }
        return version;
    }

    private boolean mergeIdentity(Versioned<Identity> partner) {
        partnerIdentityVersion = Math.max(partnerIdentityVersion, partner.version());
        Versioned<Identity> mine = noteIdentity();
        if (mine == null || !adopt(mine.version(), mine.value(), partner.version(), partner.value())) {
            return false;
        }
        engine.applyIdentity(partner.value());
        settle(IDENTITY_VERSION, IDENTITY_SEEN, partner.version(),
                engine.identity() == null ? partner.value().fields() : engine.identity().fields());
        return true;
    }

    private boolean mergeDoctrine(Versioned<Doctrine> partner) {
        partnerDoctrineVersion = Math.max(partnerDoctrineVersion, partner.version());
        Versioned<Doctrine> mine = noteDoctrine();
        if (mine == null || !adopt(mine.version(), mine.value(), partner.version(), partner.value())) {
            return false;
        }
        engine.applyDoctrine(partner.value());
        settle(DOCTRINE_VERSION, DOCTRINE_SEEN, partner.version(),
                engine.doctrine() == null ? partner.value().fields() : engine.doctrine().fields());
        return true;
    }

    /** Latest edit wins; at equal versions the host's value stands. */
    private boolean adopt(long myVersion, Object myValue, long theirVersion, Object theirValue) {
        if (Objects.equals(myValue, theirValue)) {
            return false;
        }
        if (theirVersion != myVersion) {
            return theirVersion > myVersion;
        }
        return !engine.isHost();
    }

    /** Records an adopted value as seen, so the next poll does not take it for a local edit. */
    private void settle(String versionKey, String seenKey, long version, List<String> appliedFields) {
        store(versionKey, version);
        engine.store(seenKey, encodeFields(appliedFields));
    }

    // ---- feed -----------------------------------------------------------------------------------

    /** What the local player is told about one received state: at most one line per part. */
    static List<String> feedLines(Applied applied) {
        List<String> lines = new ArrayList<>();
        if (!applied.abilities().isEmpty()) {
            lines.add("Co-op: you learned " + joinNames(applied.abilities())
                    + " from your partner (see your ability bar).");
        }
        if (applied.systems() > 0 || applied.discovered() > 0) {
            List<String> parts = new ArrayList<>();
            if (applied.systems() > 0) {
                parts.add(count(applied.systems(), "explored star system", "explored star systems"));
            }
            if (applied.discovered() > 0) {
                parts.add(count(applied.discovered(), "discovery", "discoveries"));
            }
            lines.add("Co-op: your partner's map added " + String.join(" and ", parts) + " to yours.");
        }
        if (applied.topographyRestarted()) {
            lines.add("Co-op: your partner completed the hyperspace topography survey and got the"
                    + " Topographic Data; your shared survey starts again with theirs.");
        } else if (applied.topographyGain() > 0) {
            lines.add("Co-op: +" + applied.topographyGain()
                    + " hyperspace topography from your partner's readings.");
        }
        if (applied.identity()) {
            lines.add("Co-op: your partner changed your faction's name or flag.");
        }
        if (applied.doctrine()) {
            lines.add("Co-op: your partner changed your faction's fleet doctrine.");
        }
        if (!applied.contacts().isEmpty()) {
            lines.add("Co-op: " + joinNames(applied.contacts()) + " "
                    + (applied.contacts().size() == 1 ? "is" : "are")
                    + " now your contact" + (applied.contacts().size() == 1 ? "" : "s")
                    + " too, through your partner.");
        }
        return lines;
    }

    private static String joinNames(List<String> names) {
        if (names.size() == 1) {
            return names.get(0);
        }
        if (names.size() <= 4) {
            return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
        }
        return String.join(", ", names.subList(0, 3)) + " and " + (names.size() - 3) + " more";
    }

    private static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    // ---- helpers --------------------------------------------------------------------------------

    static Set<String> withoutCoopAbilities(Set<String> ids) {
        Set<String> out = new TreeSet<>();
        for (String id : ids) {
            if (id != null && !id.isBlank() && !id.startsWith(COOP_ABILITY_PREFIX)) {
                out.add(id);
            }
        }
        return out;
    }

    private static String encodeFields(List<String> fields) {
        StringBuilder out = new StringBuilder();
        for (String field : fields) {
            if (out.length() > 0) {
                out.append('|');
            }
            out.append(CoopDelimited.field(field));
        }
        return out.toString();
    }

    private long storedLong(String key) {
        return parseLong(engine.stored(key));
    }

    private void store(String key, long value) {
        String text = Long.toString(value);
        if (!text.equals(engine.stored(key))) {
            engine.store(key, text);
        }
    }

    private static long parseLong(String text) {
        if (text == null || text.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
