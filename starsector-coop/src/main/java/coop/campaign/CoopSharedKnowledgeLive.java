package coop.campaign;

import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CharacterDataAPI;
import com.fs.starfarer.api.campaign.CustomCampaignEntityAPI;
import com.fs.starfarer.api.campaign.CustomEntitySpecAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FactionDoctrineAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI;
import com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotsAPI;
import com.fs.starfarer.api.campaign.PersonImportance;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.ids.Abilities;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.contacts.ContactIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.ht.HyperspaceTopographyEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.misc.WarningBeaconIntel;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseMissionHub;
import com.fs.starfarer.api.impl.campaign.rulecmd.AddAbility;
import com.fs.starfarer.api.loading.AbilitySpecAPI;
import com.fs.starfarer.api.util.Misc;

import coop.config.CoopArchonMode;
import coop.fleet.CoopEntityIds;
import coop.ui.CoopFeed;
import coop.util.CoopLog;

/**
 * The live {@link CoopSharedKnowledge.Engine}: every game read and write the shared-knowledge rules
 * make, each wrapped so one failing call costs only its own part of the state.
 *
 * <p>Every write mirrors what vanilla does at the same moment, minus what is already shared:
 * <ul>
 *   <li>an ability goes through vanilla's {@code AddAbility} rule command, onto a free bar slot, and
 *   Reverse Polarity and Generate Slipsurge onto the hyperspace alternate of Scavenge and Distress
 *   Call, as {@code HyperspaceTopographyEventIntel.addAbility} places them;</li>
 *   <li>a discovery does what {@code CoreDiscoverEntityPlugin.discoverEntity} does to the entity
 *   (clears discoverable and the sensor profile; a warning beacon gets its intel) but pays no
 *   discovery experience, because the discoverer's experience is already mirrored, and fires no
 *   discovery listeners, which belong to the player who found it;</li>
 *   <li>the topography bar moves through vanilla's own {@code setProgress}, so each stage reached
 *   gives its reward here;</li>
 *   <li>a contact is made with vanilla's {@code ContactIntel} and {@code develop}.</li>
 * </ul>
 */
public final class CoopSharedKnowledgeLive implements CoopSharedKnowledge.Engine {

    private final BooleanSupplier isHost;

    public CoopSharedKnowledgeLive(BooleanSupplier isHost) {
        this.isHost = Objects.requireNonNull(isHost, "isHost");
    }

    @Override
    public boolean ruleOn(String key) {
        return CoopArchonMode.on(key);
    }

    @Override
    public boolean isHost() {
        return isHost.getAsBoolean();
    }

    // ---- abilities ------------------------------------------------------------------------------

    @Override
    public Set<String> learnedAbilities() {
        try {
            CharacterDataAPI character = sector().getCharacterData();
            Set<String> known = character == null ? null : character.getAbilities();
            return known == null ? Set.of() : new LinkedHashSet<>(known);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the learned abilities", ex);
            return Set.of();
        }
    }

    @Override
    public String learnAbility(String abilityId) {
        try {
            SectorAPI sector = sector();
            AbilitySpecAPI spec = Global.getSettings().getAbilitySpec(abilityId);
            CharacterDataAPI character = sector.getCharacterData();
            if (spec == null || character == null || character.getAbilities().contains(abilityId)) {
                return null;
            }
            boolean hyperAlternate = Abilities.REVERSE_POLARITY.equals(abilityId)
                    || Abilities.GENERATE_SLIPSURGE.equals(abilityId);
            List<Misc.Token> params = new ArrayList<>();
            params.add(new Misc.Token(abilityId, Misc.TokenType.LITERAL));
            if (hyperAlternate) {
                // Vanilla's topography event gives these two no slot of their own.
                params.add(new Misc.Token("-1", Misc.TokenType.LITERAL));
            }
            new AddAbility().execute(null, null, params, null);
            CampaignFleetAPI fleet = sector.getPlayerFleet();
            if (fleet != null && fleet.getAbility(abilityId) == null) {
                fleet.addAbility(abilityId);
            }
            if (hyperAlternate) {
                placeHyperAlternate(abilityId);
            }
            CoopLog.info(CoopSharedKnowledgeLive.class, "Coop learned the partner's ability " + abilityId);
            return spec.getName() == null || spec.getName().isBlank() ? abilityId : spec.getName();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not learn ability " + abilityId, ex);
            return null;
        }
    }

    /** {@code HyperspaceTopographyEventIntel.addAbility}'s slot rule, which needs no event to run. */
    private static void placeHyperAlternate(String abilityId) {
        AbilitySlotsAPI slots = sector().getUIData().getAbilitySlotsAPI();
        String host = Abilities.REVERSE_POLARITY.equals(abilityId) ? Abilities.SCAVENGE : Abilities.DISTRESS_CALL;
        int current = slots.getCurrBarIndex();
        try {
            for (int bar = 0; bar < 5; bar++) {
                slots.setCurrBarIndex(bar);
                for (AbilitySlotAPI slot : slots.getCurrSlotsCopy()) {
                    if (host.equals(slot.getAbilityId())) {
                        slot.setInHyperAbilityId(abilityId);
                        return;
                    }
                }
            }
        } finally {
            slots.setCurrBarIndex(current);
        }
    }

    // ---- map ------------------------------------------------------------------------------------

    @Override
    public Set<String> enteredSystems() {
        Set<String> out = new LinkedHashSet<>();
        try {
            for (StarSystemAPI system : sector().getStarSystems()) {
                if (system != null && system.getId() != null && system.isEnteredByPlayer()) {
                    out.add(system.getId());
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the entered star systems", ex);
        }
        return out;
    }

    @Override
    public boolean markSystemEntered(String systemId) {
        try {
            for (StarSystemAPI system : sector().getStarSystems()) {
                if (system != null && systemId.equals(system.getId())) {
                    if (system.isEnteredByPlayer()) {
                        return false;
                    }
                    system.setEnteredByPlayer(true);
                    return true;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not mark " + systemId + " entered", ex);
        }
        return false;
    }

    @Override
    public Map<String, String> discoveredEntities() {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            for (LocationAPI location : sector().getAllLocations()) {
                if (location == null) {
                    continue;
                }
                for (CustomCampaignEntityAPI entity : location.getCustomEntities()) {
                    if (wasDiscovered(entity)) {
                        String key = CoopEntityIds.keyOf(entity);
                        if (key != null && !key.isEmpty()) {
                            out.put(key, entity.getCustomEntityType());
                        }
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the discovered entities", ex);
        }
        return out;
    }

    /**
     * A type that starts out waiting to be discovered, on an entity that no longer is. Replicated
     * entities (cargo pods, built relays) are left out: their engine ids differ per client.
     */
    private static boolean wasDiscovered(CustomCampaignEntityAPI entity) {
        if (entity == null || entity.isDiscoverable() || entity.getCustomEntityType() == null) {
            return false;
        }
        CustomEntitySpecAPI spec = entity.getCustomEntitySpec();
        if (spec == null || !spec.isDiscoverable()) {
            return false;
        }
        return entity.getMemoryWithoutUpdate() == null
                || !entity.getMemoryWithoutUpdate().contains(CoopWorldEntitySpawn.COOP_ENTITY_TAG);
    }

    @Override
    public boolean markDiscovered(String entityId, String customEntityType) {
        try {
            SectorEntityToken entity = CoopEntityIds.byId(sector(), entityId);
            if (entity == null || !entity.isDiscoverable()
                    || !Objects.equals(customEntityType, entity.getCustomEntityType())) {
                return false;
            }
            entity.setDiscoverable(null);
            entity.setSensorProfile(null);
            if (entity.hasTag(Tags.WARNING_BEACON)) {
                sector().getIntelManager().addIntel(new WarningBeaconIntel(entity), true);
            }
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not discover " + entityId, ex);
            return false;
        }
    }

    // ---- topography -----------------------------------------------------------------------------

    @Override
    public int topographyProgress() {
        try {
            HyperspaceTopographyEventIntel event = HyperspaceTopographyEventIntel.get();
            return event == null ? -1 : event.getProgress();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the topography bar", ex);
            return -1;
        }
    }

    @Override
    public int topographyMax() {
        try {
            HyperspaceTopographyEventIntel event = HyperspaceTopographyEventIntel.get();
            return event == null ? HyperspaceTopographyEventIntel.PROGRESS_MAX : event.getMaxProgress();
        } catch (RuntimeException | LinkageError ex) {
            return 1000;
        }
    }

    @Override
    public int writeTopographyProgress(int progress) {
        try {
            HyperspaceTopographyEventIntel event = HyperspaceTopographyEventIntel.get();
            if (event == null) {
                // Vanilla's own lazy creation (addFactorCreateIfNecessary), without a notification:
                // the feed line says where the readings came from.
                event = new HyperspaceTopographyEventIntel(null, false);
            }
            event.setProgress(progress);
            return event.getProgress();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not move the topography bar", ex);
            return topographyProgress();
        }
    }

    // ---- faction identity and doctrine ----------------------------------------------------------

    @Override
    public CoopSharedKnowledge.Identity identity() {
        try {
            FactionAPI faction = sector().getPlayerFaction();
            if (faction == null) {
                return null;
            }
            Color secondary = faction.getSecondaryColorOverride();
            return new CoopSharedKnowledge.Identity(faction.getDisplayNameOverride(),
                    faction.getDisplayNameWithArticleOverride(), faction.getDisplayIsOrAreOverride(),
                    faction.getShipNamePrefixOverride(), faction.getPersonNamePrefixAOrAnOverride(),
                    faction.getFactionLogoOverride(), faction.getFactionCrestOverride(),
                    secondary == null ? "" : Integer.toHexString(secondary.getRGB()),
                    faction.getSecondaryColorSegmentsOverride(), faction.getDescIdOverride());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the faction's look", ex);
            return null;
        }
    }

    @Override
    public void applyIdentity(CoopSharedKnowledge.Identity identity) {
        try {
            FactionAPI faction = sector().getPlayerFaction();
            faction.setDisplayNameOverride(orNull(identity.displayName()));
            faction.setDisplayNameWithArticleOverride(orNull(identity.displayNameWithArticle()));
            faction.setDisplayIsOrAreOverride(orNull(identity.isOrAre()));
            faction.setShipNamePrefixOverride(orNull(identity.shipNamePrefix()));
            faction.setPersonNamePrefixAOrAnOverride(orNull(identity.personNamePrefixAOrAn()));
            faction.setFactionLogoOverride(orNull(identity.logo()));
            faction.setFactionCrestOverride(orNull(identity.crest()));
            faction.setSecondaryColorOverride(color(identity.secondaryColor()));
            faction.setSecondaryColorSegmentsOverride(identity.secondarySegments());
            faction.setDescIdOverride(orNull(identity.descId()));
            CoopLog.info(CoopSharedKnowledgeLive.class, "Coop applied the partner's faction look name="
                    + identity.displayName() + " crest=" + identity.crest());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not apply the faction's look", ex);
        }
    }

    @Override
    public CoopSharedKnowledge.Doctrine doctrine() {
        try {
            FactionDoctrineAPI d = sector().getPlayerFaction().getDoctrine();
            return d == null ? null : new CoopSharedKnowledge.Doctrine(d.getWarships(), d.getCarriers(),
                    d.getPhaseShips(), d.getOfficerQuality(), d.getShipQuality(), d.getNumShips(),
                    d.getShipSize(), d.getAggression());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the fleet doctrine", ex);
            return null;
        }
    }

    @Override
    public void applyDoctrine(CoopSharedKnowledge.Doctrine doctrine) {
        try {
            FactionDoctrineAPI d = sector().getPlayerFaction().getDoctrine();
            d.setWarships(doctrine.warships());
            d.setCarriers(doctrine.carriers());
            d.setPhaseShips(doctrine.phaseShips());
            d.setOfficerQuality(doctrine.officerQuality());
            d.setShipQuality(doctrine.shipQuality());
            d.setNumShips(doctrine.numShips());
            d.setShipSize(doctrine.shipSize());
            d.setAggression(doctrine.aggression());
            CoopLog.info(CoopSharedKnowledgeLive.class, "Coop applied the partner's fleet doctrine " + doctrine);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not apply the fleet doctrine", ex);
        }
    }

    // ---- contacts -------------------------------------------------------------------------------

    @Override
    public Map<String, CoopSharedKnowledge.Contact> developedContacts() {
        Map<String, CoopSharedKnowledge.Contact> out = new LinkedHashMap<>();
        try {
            for (IntelInfoPlugin plugin : sector().getIntelManager().getIntel(ContactIntel.class)) {
                if (!(plugin instanceof ContactIntel intel) || intel.isEnding() || intel.isEnded()) {
                    continue;
                }
                ContactIntel.ContactState state = intel.getState();
                if (state != ContactIntel.ContactState.NON_PRIORITY && state != ContactIntel.ContactState.PRIORITY
                        && state != ContactIntel.ContactState.SUSPENDED) {
                    continue;
                }
                PersonAPI person = intel.getPerson();
                MarketAPI market = marketOf(intel);
                if (person == null || person.getId() == null || market == null || market.getId() == null) {
                    continue;
                }
                FullName name = person.getName();
                String wireId = CoopContactPeople.wireId(person);
                out.put(wireId, new CoopSharedKnowledge.Contact(wireId, market.getId(),
                        name == null ? "" : name.getFirst(), name == null ? "" : name.getLast(),
                        name == null || name.getGender() == null ? "" : name.getGender().name(),
                        person.getPortraitSprite(),
                        person.getFaction() == null ? "" : person.getFaction().getId(),
                        person.getRankId(), person.getPostId(),
                        person.getImportance() == null ? "" : person.getImportance().name(),
                        CoopSharedKnowledge.Contact.joinTags(CoopContactPeople.contactTags(person)),
                        person.getRelToPlayer() == null ? Float.NaN : person.getRelToPlayer().getRel()));
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not read the contacts", ex);
        }
        return out;
    }

    /** {@code ContactIntel} keeps its market protected; its map location is that market's entity. */
    private static MarketAPI marketOf(ContactIntel intel) {
        SectorEntityToken where = intel.getMapLocation(null);
        if (where != null && where.getMarket() != null) {
            return where.getMarket();
        }
        PersonAPI person = intel.getPerson();
        return person == null ? null : person.getMarket();
    }

    @Override
    public boolean addContact(CoopSharedKnowledge.Contact contact) {
        try {
            SectorAPI sector = sector();
            MarketAPI market = sector.getEconomy().getMarket(contact.marketId());
            if (market == null) {
                return false;
            }
            PersonAPI person = findPerson(sector, market, contact);
            if (person == null) {
                person = makePerson(contact);
                market.addPerson(person);
                sector.getImportantPeople().addPerson(person);
            }
            CoopContactPeople.rememberPartnerId(person, contact.personId());
            ContactIntel existing = ContactIntel.getContactIntel(person);
            if (existing != null) {
                if (existing.getState() != ContactIntel.ContactState.POTENTIAL
                        || existing.isEnding() || existing.isEnded()) {
                    return false;
                }
                takeTypeAndRel(person, contact.tagList(), contact.rel());
                developWithinLimit(existing, person);
                return true;
            }
            takeTypeAndRel(person, contact.tagList(), contact.rel());
            boolean overLimit = ContactIntel.getCurrentContacts() >= ContactIntel.getMaxContacts();
            ContactIntel intel = new ContactIntel(person, market);
            sector.getIntelManager().addIntel(intel, false);
            developWithinLimit(intel, person, overLimit);
            CoopLog.info(CoopSharedKnowledgeLive.class, "Coop added the partner's contact " + contact.personId()
                    + " at " + contact.marketId() + (overLimit ? " (suspended: over the contact limit)" : ""));
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not add contact " + contact.personId(), ex);
            return false;
        }
    }

    @Override
    public void updateContact(String personId, List<String> addTags, float rel) {
        try {
            PersonAPI person = CoopContactPeople.find(sector(), personId);
            if (person == null) {
                return;
            }
            takeTypeAndRel(person, addTags, rel);
            CoopLog.info(CoopSharedKnowledgeLive.class, "Coop updated contact " + personId + " tags+" + addTags
                    + (Float.isNaN(rel) ? "" : " rel=" + rel));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not update contact " + personId, ex);
        }
    }

    @Override
    public boolean dropContact(String personId) {
        try {
            PersonAPI person = CoopContactPeople.find(sector(), personId);
            ContactIntel intel = person == null ? null : ContactIntel.getContactIntel(person);
            if (intel == null || intel.isEnding() || intel.isEnded()) {
                return false;
            }
            // Quietly, as the intel screen's Remove button does: loseContact would tell this
            // player the contact was lost, which is the partner's story, not theirs.
            intel.endImmediately();
            CoopLog.info(CoopSharedKnowledgeLive.class, "Coop ended contact " + personId
                    + ": the partner removed or lost it");
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not end contact " + personId, ex);
            return false;
        }
    }

    /** The partner's contact types (added, never removed) and, unless NaN, its relationship (#7). */
    private static void takeTypeAndRel(PersonAPI person, List<String> tags, float rel) {
        for (String tag : tags) {
            if (!person.hasTag(tag)) {
                person.addTag(tag);
            }
        }
        if (!Float.isNaN(rel) && person.getRelToPlayer() != null) {
            person.getRelToPlayer().setRel(rel);
        }
    }

    private static void developWithinLimit(ContactIntel intel, PersonAPI person) {
        developWithinLimit(intel, person, ContactIntel.getCurrentContacts() >= ContactIntel.getMaxContacts());
    }

    /** Develops it, or, over the local limit, suspends it as vanilla's Suspend button does. */
    private static void developWithinLimit(ContactIntel intel, PersonAPI person, boolean overLimit) {
        intel.develop(null);
        if (overLimit) {
            intel.setState(ContactIntel.ContactState.SUSPENDED);
            person.getMemoryWithoutUpdate().set(BaseMissionHub.CONTACT_SUSPENDED, true);
        }
    }

    /**
     * The local copy of the partner's contact: the same id first (important people, and people this
     * mod already copied), then the same name and post at the same market, because market people are
     * minted per engine and the same officer has a different id on each.
     */
    private static PersonAPI findPerson(SectorAPI sector, MarketAPI market, CoopSharedKnowledge.Contact contact) {
        PersonAPI byId = sector.getImportantPeople() == null ? null
                : sector.getImportantPeople().getPerson(contact.personId());
        if (byId != null) {
            return byId;
        }
        PersonAPI byName = null;
        for (PersonAPI person : market.getPeopleCopy()) {
            if (person == null) {
                continue;
            }
            if (contact.personId().equals(person.getId())) {
                return person;
            }
            FullName name = person.getName();
            if (byName == null && name != null && contact.firstName().equals(name.getFirst())
                    && contact.lastName().equals(name.getLast())
                    && Objects.equals(contact.postId(), person.getPostId() == null ? "" : person.getPostId())) {
                byName = person;
            }
        }
        return byName;
    }

    private static PersonAPI makePerson(CoopSharedKnowledge.Contact contact) {
        PersonAPI person = Global.getFactory().createPerson();
        person.setId(contact.personId());
        FullName.Gender gender;
        try {
            gender = contact.gender().isEmpty() ? FullName.Gender.ANY : FullName.Gender.valueOf(contact.gender());
        } catch (IllegalArgumentException ex) {
            gender = FullName.Gender.ANY;
        }
        person.setName(new FullName(contact.firstName(), contact.lastName(), gender));
        if (!contact.portrait().isEmpty()) {
            person.setPortraitSprite(contact.portrait());
        }
        if (!contact.factionId().isEmpty()) {
            person.setFaction(contact.factionId());
        }
        if (!contact.rankId().isEmpty()) {
            person.setRankId(contact.rankId());
        }
        if (!contact.postId().isEmpty()) {
            person.setPostId(contact.postId());
        }
        if (!contact.importance().isEmpty()) {
            try {
                person.setImportance(PersonImportance.valueOf(contact.importance()));
            } catch (IllegalArgumentException ex) {
                // An importance this build does not have; the person keeps the default.
            }
        }
        return person;
    }

    // ---- save and feed --------------------------------------------------------------------------

    @Override
    public String stored(String key) {
        try {
            Object value = sector().getPersistentData().get(key);
            return value == null ? null : String.valueOf(value);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    @Override
    public void store(String key, String value) {
        try {
            sector().getPersistentData().put(key, value);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedKnowledgeLive.class, "Coop could not save " + key, ex);
        }
    }

    @Override
    public void notice(String line) {
        CoopFeed.post(line, null);
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static SectorAPI sector() {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            throw new IllegalStateException("no sector");
        }
        return sector;
    }

    private static String orNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static Color color(String hex) {
        if (hex == null || hex.isEmpty()) {
            return null;
        }
        try {
            return new Color((int) Long.parseLong(hex, 16), true);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
