package forge.web.accounts;

import forge.card.CardEdition;
import forge.item.BoosterPack;
import forge.item.PaperCard;
import forge.item.SealedTemplate;
import forge.model.FModel;
import forge.util.Localizer;

import java.util.List;

/**
 * The kinds of pack a collection keeps (Forja-Mágica). A kind is "booster:CODE" for an edition's draft or play booster, which Forge
 * keeps under "Draft", or "booster:CODE:TYPE" for its other boosters, such as Set and Collector boosters.
 */
public final class PackKinds {
    public static final String DRAFT = "Draft";
    private static final String PREFIX = "booster:";

    private PackKinds() {
    }

    /** An edition's booster of a type, as a collection names it. */
    public static String id(final CardEdition edition, final String type) {
        return PREFIX + edition.getCode() + (DRAFT.equals(type) ? "" : ":" + type);
    }

    private static CardEdition edition(final String kind) {
        if (!kind.startsWith(PREFIX)) {
            return null;
        }
        final String rest = kind.substring(PREFIX.length());
        final int colon = rest.indexOf(':');
        return FModel.getMagicDb().getEditions().get(colon < 0 ? rest : rest.substring(0, colon));
    }

    private static String type(final String kind) {
        final String rest = kind.substring(PREFIX.length());
        final int colon = rest.indexOf(':');
        return colon < 0 ? DRAFT : rest.substring(colon + 1);
    }

    /** The cards of a new pack of a kind, or null when Forge cannot make that kind. */
    public static List<PaperCard> cards(final String kind) {
        final CardEdition edition = edition(kind);
        if (edition == null) {
            return null;
        }
        final String type = type(kind);
        final SealedTemplate template = edition.getBoosterTemplate(type);
        return template == null ? null : new BoosterPack(edition.getName() + " " + type, template).getCards();
    }

    /** What the page calls a kind of pack. */
    public static String name(final String kind) {
        final CardEdition edition = edition(kind);
        if (edition == null) {
            return kind;
        }
        final String key = switch (type(kind)) {
            case DRAFT -> "lblWebCollectionBoosterOf";
            case "Set" -> "lblWebCollectionSetBoosterOf";
            case "Collector" -> "lblWebCollectionCollectorBoosterOf";
            default -> null;
        };
        return key == null ? type(kind) + " Booster " + edition.getName() : Localizer.getInstance().getMessage(key, edition.getName());
    }
}
