package forge.web.conquest;

import forge.card.CardRarity;
import forge.card.ColorSet;
import forge.card.MagicColor;
import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestPlane;
import forge.gamemodes.planarconquest.ConquestPreferences.CQPref;
import forge.gamemodes.planarconquest.ConquestUtil;
import forge.gamemodes.planarconquest.ConquestUtil.CMCFilter;
import forge.gamemodes.planarconquest.ConquestUtil.RarityFilter;
import forge.gamemodes.planarconquest.ConquestUtil.TypeFilter;
import forge.item.PaperCard;
import forge.util.Aggregates;
import forge.util.MyRandom;
import forge.web.protocol.FromBrowser.ConquestAetherAsk;
import forge.web.protocol.ToBrowser.ConquestAether;
import forge.web.protocol.ToBrowser.ConquestPrizeCard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Aether (Forja-Mágica): Aether shards buy a random card of the current plane that the conquest has not unlocked, among those
 * that pass four filters. The pools, the cost and the odds are those of the mobile app's Aether screen. The browser keeps the
 * filters and sends them with every question, so nothing is kept here. Everything runs under the conquests' lock.
 */
final class ConquestAetherPulls {
    private ConquestAetherPulls() {
    }

    /** The filters as the browser named them. A name it did not send, or that is not a filter, is the mobile app's starting choice. */
    private record Filters(ColorSet colors, TypeFilter type, RarityFilter rarity, CMCFilter cmc) {
        static Filters of(final ConquestData model, final ConquestAetherAsk ask) {
            return new Filters(ask.colors() == null ? model.getSelectedCommander().getCard().getRules().getColorIdentity() : allowed(ask.colors()),
                    named(TypeFilter.values(), ask.type(), TypeFilter.CREATURE), named(RarityFilter.values(), ask.rarity(), RarityFilter.COMMON),
                    named(CMCFilter.values(), ask.cmc(), CMCFilter.CMC_LOW_MID));
        }

        boolean passes(final PaperCard card) {
            return card.getRules().getColorIdentity().hasNoColorsExcept(colors) && type.test(card) && rarity.test(card) && cmc.test(card);
        }
    }

    private static ColorSet allowed(final String letters) {
        final StringBuilder known = new StringBuilder();
        for (final char c : letters.toUpperCase().toCharArray()) {
            if ("WUBRG".indexOf(c) >= 0 && known.indexOf(String.valueOf(c)) < 0) {
                known.append(c);
            }
        }
        return ColorSet.fromNames(known.toString().toCharArray());
    }

    private static <T extends Enum<T>> T named(final T[] values, final String name, final T otherwise) {
        for (final T value : values) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return otherwise;
    }

    /** The three pools the mobile app counts: every card left to unlock, those the filters let through, and those of exactly the chosen rarity. */
    private record Pools(Set<PaperCard> all, Set<PaperCard> filtered, Set<PaperCard> strict) {
        static Pools of(final ConquestData model, final Filters filters) {
            final ConquestPlane plane = model.getCurrentPlane();
            final ColorSet identity = model.getSelectedCommander().getCard().getRules().getColorIdentity();
            final CardRarity chosen = filters.rarity().getRarity();
            final Set<PaperCard> all = new HashSet<>();
            final Set<PaperCard> filtered = new HashSet<>();
            final Set<PaperCard> strict = new HashSet<>();
            for (final PaperCard original : plane.getCardPool().getAllCards()) {
                final PaperCard card = plane.awardablePrint(original);
                // Basic lands are never pulled
                if (card == null || model.hasUnlockedCard(card) || model.hasUnlockedCard(original) || card.getRules().getType().isBasicLand()
                        || !all.add(card)) {
                    continue;
                }
                if (filters.passes(card)) {
                    filtered.add(card);
                    if (chosen == card.getRarity()) {
                        strict.add(card);
                    }
                } else if (card.getRarity() == CardRarity.BasicLand && !card.isVeryBasicLand() && !card.getName().equals("Wastes")
                        && !MagicColor.Constant.SNOW_LANDS.contains(card.getName()) && chosen == CardRarity.Common
                        && filters.cmc() == CMCFilter.CMC_LOW && card.getRules().getColorIdentity().hasNoColorsExcept(identity)) {
                    // Lands printed at the basic land rarity come with the cheap commons
                    filtered.add(card);
                }
            }
            return new Pools(all, filtered, strict);
        }
    }

    /** Answers the browser's question, pulling a card first when it asks for one. problem is set when the pull could not be made. */
    static ConquestAether answer(final ConquestData model, final ConquestAetherAsk ask) {
        final Filters filters = Filters.of(model, ask);
        Pools pools = Pools.of(model, filters);
        PaperCard pulled = null;
        if (ask.pull()) {
            pulled = pull(model, filters, pools);
            if (pulled != null) {
                pools = Pools.of(model, filters);
            }
        }
        final List<String> odds = new ArrayList<>();
        for (final RarityFilter rarity : RarityFilter.values()) {
            odds.add(rarity.toString());
        }
        final StringBuilder letters = new StringBuilder();
        for (final MagicColor.Color color : filters.colors().getOrderedColors()) {
            // A set with no colour lists the colourless symbol
            final String letter = color.getSymbol().replaceAll("[{}]", "");
            if ("WUBRG".contains(letter)) {
                letters.append(letter);
            }
        }
        return new ConquestAether(letters.toString(), filters.type().name(), filters.rarity().name(), filters.cmc().name(), model.getAEtherShards(),
                pools.filtered().isEmpty() ? 0 : cost(filters), pools.strict().size(), pools.filtered().size(), pools.all().size(), odds,
                pulled == null ? null : new ConquestPrizeCard(pulled.getName(), pulled.getImageKey(false), pulled.getRarity().name(), 0),
                ask.pull() && pulled == null);
    }

    private static int cost(final Filters filters) {
        return ConquestUtil.getShardValue(filters.rarity().getRarity(), CQPref.AETHER_BASE_PULL_COST);
    }

    /** The mobile app's pull: the rarity is drawn by the filter's odds and falls back to a lower one while no card of it is left. */
    private static PaperCard pull(final ConquestData model, final Filters filters, final Pools pools) {
        final int cost = cost(filters);
        if (pools.filtered().isEmpty() || pools.strict().isEmpty() || model.getAEtherShards() < cost) {
            return null;
        }
        final CardRarity lowest = filters.rarity().getRarity();
        CardRarity rarity = filters.rarity().getRarity(MyRandom.getRandom().nextDouble());
        List<PaperCard> rewards;
        while (true) {
            rewards = new ArrayList<>();
            for (final PaperCard card : pools.filtered()) {
                if (rarity == card.getRarity() || rarity == CardRarity.Rare && card.getRarity() == CardRarity.Special
                        || rarity == CardRarity.Common && card.getRarity() == CardRarity.BasicLand) {
                    rewards.add(card);
                }
            }
            if (!rewards.isEmpty() || rarity == lowest) {
                break;
            }
            if (rarity == CardRarity.MythicRare) {
                rarity = CardRarity.Rare;
            } else if (rarity == CardRarity.Rare) {
                rarity = CardRarity.Uncommon;
            } else if (rarity == CardRarity.Uncommon) {
                rarity = CardRarity.Common;
            } else {
                break;
            }
        }
        final PaperCard card = rewards.isEmpty() ? null : Aggregates.random(rewards);
        if (card == null || !model.spendAEtherShards(cost)) {
            return null;
        }
        model.unlockCard(card);
        model.saveData();
        return card;
    }
}
