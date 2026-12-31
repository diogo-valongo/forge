package forge.web.match;

import forge.game.GameView;
import forge.game.card.CardView;
import forge.game.card.CardView.CardStateView;
import forge.game.player.PlayerView;
import forge.gamemodes.net.DeltaPacket;
import forge.gamemodes.net.server.DeltaSyncManager;
import forge.trackable.TrackableProperty;
import forge.trackable.TrackableTypes;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Takes out of a state message what this seat may not know. The host sends every client the whole game, and other clients hide
 * cards when they draw them. A browser's player can read everything the page receives, so the web hides them before sending.
 * A card is sent again in full when the seat may see it, and sent again without its identity when the seat no longer may.
 */
final class HiddenCards {
    /** How much of a card the browser is sent. BACK is a card on the table whose face this seat may not see, such as an opponent's morph. */
    private enum Shown { NOTHING, BACK, ALL }

    /** What a card shows of itself while it is hidden: where it is, whose it is and what lies on it. */
    private static final Set<TrackableProperty> OF_A_HIDDEN_CARD = EnumSet.of(TrackableProperty.Owner, TrackableProperty.Controller,
            TrackableProperty.Zone, TrackableProperty.Facedown, TrackableProperty.FacedownImageKey, TrackableProperty.Foretold,
            TrackableProperty.Counters, TrackableProperty.HiddenId, TrackableProperty.ExiledWith);
    /** What a face-down card on the table would tell about its face. */
    private static final Set<TrackableProperty> OF_THE_FACE = EnumSet.of(TrackableProperty.AlternateState, TrackableProperty.LeftSplitState,
            TrackableProperty.RightSplitState, TrackableProperty.PaperCardBackup, TrackableProperty.PaperFoil, TrackableProperty.SplitCard,
            TrackableProperty.FlipCard, TrackableProperty.DoubleFaced, TrackableProperty.Modal, TrackableProperty.Secondary,
            TrackableProperty.Room, TrackableProperty.PreparedSpell, TrackableProperty.CanSpecialize);
    /** The piles whose order nobody knows. */
    private static final Set<TrackableProperty> PILES = EnumSet.of(TrackableProperty.Library, TrackableProperty.PlanarDeck,
            TrackableProperty.SchemeDeck, TrackableProperty.AttractionDeck, TrackableProperty.ContraptionDeck);
    private static final int STATES_PER_CARD = 16;

    private final Supplier<GameView> game;
    private final Predicate<CardView> maySee;
    private final Predicate<CardView> maySeeFace;
    /** How each card was last sent, by its key. */
    private final Map<Integer, Shown> sent = new HashMap<>();

    /** maySee is for the card where it lies. maySeeFace is for the face of a face-down card. */
    HiddenCards(final Supplier<GameView> game, final Predicate<CardView> maySee, final Predicate<CardView> maySeeFace) {
        this.game = game;
        this.maySee = maySee;
        this.maySeeFace = maySeeFace;
    }

    /** The whole game as this seat may know it. */
    Map<Integer, Map<TrackableProperty, Object>> full(final Map<Integer, Map<TrackableProperty, Object>> objects) {
        sent.clear();
        judge(objects.keySet());
        return withoutSecrets(objects);
    }

    /** One update as this seat may know it, with the cards whose visibility changed added to the new objects. */
    Update update(final Map<Integer, Map<TrackableProperty, Object>> newObjects, final Map<Integer, Map<TrackableProperty, Object>> deltas) {
        final Map<Integer, Map<TrackableProperty, Object>> fresh = new LinkedHashMap<>(newObjects);
        final Map<Integer, Map<TrackableProperty, Object>> changed = new LinkedHashMap<>(deltas);
        final Map<Integer, Shown> before = new HashMap<>(sent);
        final Set<Integer> keys = new LinkedHashSet<>(sent.keySet());
        keys.addAll(newObjects.keySet());
        judge(keys);
        boolean inPile = false;
        for (final Map.Entry<Integer, Shown> now : sent.entrySet()) {
            final Shown was = before.get(now.getKey());
            if (was == null || was == now.getValue()) {
                continue;
            }
            final CardView card = card(now.getKey());
            if (card != null) {
                resend(card, fresh);
                inPile |= card.getZone() != null && PILES.contains(card.getZone().getTrackableProperty());
            }
        }
        if (inPile) {
            resendPiles(fresh, changed);
        }
        return new Update(withoutSecrets(fresh), withoutSecrets(changed));
    }

    record Update(Map<Integer, Map<TrackableProperty, Object>> newObjects, Map<Integer, Map<TrackableProperty, Object>> deltas) {
    }

    /** The keys of the cards the browser may draw. */
    List<Integer> visible() {
        final List<Integer> out = new ArrayList<>();
        sent.forEach((key, shown) -> {
            if (shown != Shown.NOTHING) {
                out.add(key);
            }
        });
        return out;
    }

    private void judge(final Iterable<Integer> keys) {
        for (final int key : keys) {
            if (DeltaPacket.getTypeFromDeltaKey(key) == DeltaPacket.TYPE_CARD_VIEW) {
                final CardView card = card(key);
                sent.put(key, card == null || !maySee.test(card) ? Shown.NOTHING
                        : card.isFaceDown() && !maySeeFace.test(card) ? Shown.BACK : Shown.ALL);
            }
        }
    }

    private CardView card(final int key) {
        final GameView gv = game.get();
        return gv == null || gv.getTracker() == null ? null
                : gv.getTracker().getObj(TrackableTypes.CardViewType, DeltaPacket.getIdFromDeltaKey(key));
    }

    private static void resend(final CardView card, final Map<Integer, Map<TrackableProperty, Object>> into) {
        into.put(DeltaPacket.makeDeltaKey(card), DeltaSyncManager.propertiesOf(card));
        for (final CardStateView state : new CardStateView[] {card.getCurrentState(), card.getAlternateState(),
                card.getLeftSplitState(), card.getRightSplitState()}) {
            if (state != null) {
                into.put(DeltaPacket.makeDeltaKey(state), DeltaSyncManager.propertiesOf(state));
            }
        }
    }

    /** A card that turned up in a pile is shown at its true place, which the browser was not told before. */
    private void resendPiles(final Map<Integer, Map<TrackableProperty, Object>> fresh, final Map<Integer, Map<TrackableProperty, Object>> changed) {
        for (final PlayerView player : game.get().getPlayers()) {
            final int key = DeltaPacket.makeDeltaKey(player);
            if (fresh.containsKey(key)) {
                continue;
            }
            final Map<TrackableProperty, Object> piles = DeltaSyncManager.propertiesOf(player);
            piles.keySet().retainAll(PILES);
            if (!piles.isEmpty()) {
                final Map<TrackableProperty, Object> props = new EnumMap<>(TrackableProperty.class);
                props.putAll(changed.getOrDefault(key, Map.of()));
                props.putAll(piles);
                changed.put(key, props);
            }
        }
    }

    private Map<Integer, Map<TrackableProperty, Object>> withoutSecrets(final Map<Integer, Map<TrackableProperty, Object>> objects) {
        final Map<Integer, Map<TrackableProperty, Object>> out = new LinkedHashMap<>();
        objects.forEach((key, props) -> {
            final Map<TrackableProperty, Object> kept = switch (DeltaPacket.getTypeFromDeltaKey(key)) {
                case DeltaPacket.TYPE_CARD_VIEW -> ofCard(sent.getOrDefault(key, Shown.NOTHING), props);
                case DeltaPacket.TYPE_CSV -> maySendState(DeltaPacket.getIdFromDeltaKey(key)) ? props : null;
                case DeltaPacket.TYPE_PLAYER_VIEW -> ofPlayer(props);
                default -> props;
            };
            if (kept != null && !kept.isEmpty()) {
                out.put(key, kept);
            }
        });
        return out;
    }

    private static Map<TrackableProperty, Object> ofCard(final Shown shown, final Map<TrackableProperty, Object> props) {
        if (shown == Shown.ALL) {
            return props;
        }
        final Map<TrackableProperty, Object> kept = new EnumMap<>(TrackableProperty.class);
        props.forEach((prop, value) -> {
            if (shown == Shown.NOTHING ? OF_A_HIDDEN_CARD.contains(prop) : !OF_THE_FACE.contains(prop)) {
                kept.put(prop, value);
            }
        });
        return kept;
    }

    private boolean maySendState(final int stateId) {
        final int key = DeltaPacket.makeDeltaKey(DeltaPacket.TYPE_CARD_VIEW, stateId / STATES_PER_CARD);
        return switch (sent.getOrDefault(key, Shown.NOTHING)) {
            case ALL -> true;
            case NOTHING -> false;
            case BACK -> {
                final CardStateView current = card(key).getCurrentState();
                yield current != null && current.getState().ordinal() == stateId % STATES_PER_CARD;
            }
        };
    }

    private Map<TrackableProperty, Object> ofPlayer(final Map<TrackableProperty, Object> props) {
        final Map<TrackableProperty, Object> out = props.isEmpty() ? new HashMap<>() : new EnumMap<>(props);
        for (final TrackableProperty pile : PILES) {
            if (out.get(pile) instanceof List<?> ids) {
                out.put(pile, unordered(ids));
            }
        }
        return out;
    }

    /** The pile with its hidden cards sorted by id among their places, so the browser cannot follow one it saw before a shuffle. A visible card keeps its place. */
    private List<Integer> unordered(final List<?> pile) {
        final List<Integer> ids = new ArrayList<>();
        pile.forEach(id -> ids.add((Integer) id));
        final var hidden = ids.stream().filter(this::isHidden).sorted().iterator();
        ids.replaceAll(id -> isHidden(id) ? hidden.next() : id);
        return ids;
    }

    private boolean isHidden(final int cardId) {
        return cardId < 0 || sent.getOrDefault(DeltaPacket.makeDeltaKey(DeltaPacket.TYPE_CARD_VIEW, cardId), Shown.NOTHING) == Shown.NOTHING;
    }
}
