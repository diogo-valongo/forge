package forge.web.conquest;

import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestPreferences;
import forge.gamemodes.planarconquest.ConquestPreferences.CQPref;
import forge.gamemodes.planarconquest.ConquestUtil;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.web.protocol.ToBrowser.ConquestCollectionCard;
import forge.web.protocol.ToBrowser.ConquestCollectionPage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The current conquest's collection and its exile (Forja-Mágica), as the mobile app's collection screen has them: a card the
 * conquest does not need is exiled for Aether shards, and an exiled card is retrieved for more shards than it gave. The rules,
 * with their refusals and the question they ask before each trade, are ConquestData's. Everything runs under the conquests' lock.
 */
final class ConquestCollection {
    private static final int PAGE = 60;
    /** The cards last listed, in the list's order. A trade names one by its place here and by its name, and is refused when they differ. */
    private List<PaperCard> shown = List.of();
    private boolean shownExiled;

    void forget() {
        shown = List.of();
    }

    /** A page of the collection or of the exile: the cards whose name holds the words, by name, from offset on. */
    ConquestCollectionPage page(final ConquestData model, final boolean exiled, final String query, final int offset) {
        final String words = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        final List<PaperCard> cards = new ArrayList<>();
        int collection = 0;
        int exile = 0;
        for (final PaperCard card : model.getUnlockedCards()) {
            final boolean inExile = model.isInExile(card);
            if (inExile) {
                exile++;
            } else {
                collection++;
            }
            if (inExile == exiled && (words.isEmpty() || card.getName().toLowerCase(Locale.ROOT).contains(words))) {
                cards.add(card);
            }
        }
        cards.sort(Comparator.comparing(PaperCard::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(PaperCard::getEdition)
                .thenComparing(PaperCard::getCollectorNumber));
        shown = cards;
        shownExiled = exiled;
        final CQPref price = exiled ? CQPref.AETHER_BASE_RETRIEVE_COST : CQPref.AETHER_BASE_EXILE_VALUE;
        final int from = Math.max(0, Math.min(offset, cards.size()));
        final List<ConquestCollectionCard> rows = new ArrayList<>();
        for (int i = from; i < Math.min(cards.size(), from + PAGE); i++) {
            final PaperCard card = cards.get(i);
            rows.add(new ConquestCollectionCard(i, card.getName(), card.getRarity().name(), card.getEdition(), card.getImageKey(false),
                    ConquestUtil.getShardValue(card, price)));
        }
        final ConquestPreferences prefs = FModel.getConquestPreferences();
        final double base = Math.max(1, prefs.getPrefInt(CQPref.AETHER_BASE_DUPLICATE_VALUE));
        return new ConquestCollectionPage(exiled, words, cards.size(), from, rows, model.getAEtherShards(), collection, exile,
                (int) Math.round(100 * prefs.getPrefInt(CQPref.AETHER_BASE_EXILE_VALUE) / base),
                (int) Math.round(100 * prefs.getPrefInt(CQPref.AETHER_BASE_RETRIEVE_COST) / base));
    }

    /**
     * Exiles a listed card, or retrieves it from exile. ConquestData says why it will not, and asks before it does, in the
     * browser. False when the list the browser saw is not the one the card was named from.
     */
    boolean trade(final ConquestData model, final boolean retrieve, final int index, final String name) {
        if (retrieve != shownExiled || index < 0 || index >= shown.size() || !shown.get(index).getName().equals(name)) {
            return false;
        }
        final PaperCard card = shown.get(index);
        if (model.isInExile(card) != retrieve) {
            return false;
        }
        if (retrieve) {
            model.retrieveCardsFromExile(List.of(card), ConquestUtil.getShardValue(card, CQPref.AETHER_BASE_RETRIEVE_COST));
        } else {
            model.exileCards(List.of(card), ConquestUtil.getShardValue(card, CQPref.AETHER_BASE_EXILE_VALUE));
        }
        return true;
    }
}
