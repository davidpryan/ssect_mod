package coop.campaign;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.ImportantPeopleAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.loading.ContactTagSpec;

/**
 * One id per contact on both games (#7). Market people are minted per engine, so the shared-contacts
 * rule may match the partner's contact to a local person with another id
 * ({@code CoopSharedKnowledgeLive.findPerson}); that local person then keeps the partner's id in its
 * memory under {@link #PARTNER_ID_KEY}. Whatever names a contact to the partner (the contact line of
 * {@code KNOWLEDGE_SET}, a person {@code REP_DELTA}) uses {@link #wireId}, and the receiver resolves
 * it with {@link #find}, which also looks past important people to market people: vanilla contacts
 * are usually not important people.
 */
public final class CoopContactPeople {

    /** Person memory key: the partner's id for this person, when it differs from the local one. */
    public static final String PARTNER_ID_KEY = "$coop_partnerPersonId";

    private CoopContactPeople() {
    }

    /** The id both games use for this person: the partner's, when recorded, else the person's own. */
    public static String wireId(PersonAPI person) {
        if (person == null) {
            return null;
        }
        try {
            MemoryAPI memory = person.getMemoryWithoutUpdate();
            String partner = memory == null ? null : memory.getString(PARTNER_ID_KEY);
            if (partner != null && !partner.isEmpty()) {
                return partner;
            }
        } catch (RuntimeException | LinkageError ex) {
            // No memory on this person; its own id stands.
        }
        return person.getId();
    }

    /** Records the partner's id on the local person, when the two differ. */
    public static void rememberPartnerId(PersonAPI person, String partnerId) {
        if (person == null || partnerId == null || partnerId.isEmpty() || partnerId.equals(person.getId())) {
            return;
        }
        MemoryAPI memory = person.getMemoryWithoutUpdate();
        if (memory != null) {
            memory.set(PARTNER_ID_KEY, partnerId);
        }
    }

    /**
     * The local person a wire id names: an important person with that id, then a market person with
     * that id, then a market person whose recorded partner id it is. Null when none.
     */
    public static PersonAPI find(SectorAPI sector, String wireId) {
        if (sector == null || wireId == null || wireId.isEmpty()) {
            return null;
        }
        ImportantPeopleAPI important = sector.getImportantPeople();
        PersonAPI byId = important == null ? null : important.getPerson(wireId);
        if (byId != null) {
            return byId;
        }
        EconomyAPI economy = sector.getEconomy();
        if (economy == null || economy.getMarketsCopy() == null) {
            return null;
        }
        PersonAPI mapped = null;
        for (MarketAPI market : economy.getMarketsCopy()) {
            List<PersonAPI> people = market == null ? null : market.getPeopleCopy();
            if (people == null) {
                continue;
            }
            for (PersonAPI person : people) {
                if (person == null) {
                    continue;
                }
                if (wireId.equals(person.getId())) {
                    return person;
                }
                if (mapped == null && wireId.equals(wireId(person))) {
                    mapped = person;
                }
            }
        }
        return mapped;
    }

    /** The person's contact-type tags ({@code contact_tag_data.csv}: trade, military, ...). */
    public static List<String> contactTags(PersonAPI person) {
        List<String> out = new ArrayList<>();
        if (person == null) {
            return out;
        }
        try {
            List<ContactTagSpec> specs = person.getSortedContactTags();
            if (specs != null) {
                for (ContactTagSpec spec : specs) {
                    if (spec != null && spec.getTag() != null) {
                        out.add(spec.getTag());
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            // No contact tag specs loaded; the person is sent with none.
        }
        return out;
    }
}
