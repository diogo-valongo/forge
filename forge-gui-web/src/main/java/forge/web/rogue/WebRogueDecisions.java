package forge.web.rogue;

import forge.gamemodes.rogue.RogueEvent;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.gamemodes.rogue.RogueRun;
import forge.gamemodes.rogue.RogueTutorial;
import forge.gamemodes.rogue.TextHelper;
import forge.gamemodes.rogue.effect.BazaarItem;
import forge.gamemodes.rogue.effect.ChestEffect;
import forge.gamemodes.rogue.effect.ChoiceRerollContext;
import forge.gamemodes.rogue.effect.CursedEffect;
import forge.gamemodes.rogue.effect.NPCEffect;
import forge.gamemodes.rogue.effect.WrathfulEffect;
import forge.gamemodes.rogue.flow.RogueDecisions;
import forge.gamemodes.rogue.npc.NPC;
import forge.gamemodes.rogue.npc.NPCContext;
import forge.gamemodes.rogue.path.NodePlanebound;
import forge.item.PaperCard;
import forge.web.protocol.FromBrowser.RogueAnswer;
import forge.web.protocol.ToBrowser.RogueCard;
import forge.web.protocol.ToBrowser.RogueChoice;
import forge.web.protocol.ToBrowser.RogueQuestion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The web client's answers to Rogue Commander's questions (Forja-Mágica). Every method runs on the flow thread: it sends the
 * question to the browser with the page and waits there for the answer. One question is open at a time, and it is sent again to
 * a browser that comes back.
 */
final class WebRogueDecisions implements RogueDecisions {
    /** An open question and where its answer goes. */
    record Pending(RogueQuestion question, CompletableFuture<RogueAnswer> answer) { }

    private final WebRogue rogue;
    private final AtomicInteger ids = new AtomicInteger();
    private volatile Pending open;

    WebRogueDecisions(final WebRogue rogue) {
        this.rogue = rogue;
    }

    Pending open() {
        return open;
    }

    /** From the browser. An answer to another question, or one the question does not offer, is dropped. */
    void answer(final RogueAnswer answer) {
        final Pending pending = open;
        if (pending == null || pending.question().id() != answer.id()) {
            return;
        }
        final RogueQuestion q = pending.question();
        final int button = answer.button();
        if (button < 0 || button >= q.choices().size() + q.buttons().size() || button < q.choices().size() && !q.choices().get(button).enabled()) {
            return;
        }
        final List<Integer> picks = answer.picks() == null ? List.of() : answer.picks();
        if (picks.size() > q.max() || new HashSet<>(picks).size() != picks.size() || picks.stream().anyMatch(i -> i == null || i < 0 || i >= q.cards().size())) {
            return;
        }
        pending.answer().complete(new RogueAnswer(answer.id(), button, picks));
    }

    /** Ends the open question without an answer. The step that asked it fails. */
    void cancel() {
        final Pending pending = open;
        if (pending != null) {
            pending.answer().cancel(false);
        }
    }

    private RogueAnswer ask(final String title, final String speaker, final String text, final List<RogueChoice> choices, final List<PaperCard> cards,
            final int min, final int max, final List<String> buttons) {
        final List<RogueCard> shown = new ArrayList<>();
        for (final PaperCard card : cards) {
            shown.add(new RogueCard(card.getName(), card.getImageKey(false), null, null, null, null));
        }
        return ask(new RogueQuestion(ids.incrementAndGet(), title == null ? "" : title, speaker, plain(text), choices, shown, min, max, buttons, null));
    }

    private RogueAnswer ask(final RogueQuestion question) {
        final Pending pending = new Pending(question, new CompletableFuture<>());
        open = pending;
        rogue.push();
        try {
            return pending.answer().join();
        } finally {
            open = null;
        }
    }

    /** Asks with buttons only, and answers the index of the one pressed. */
    private int dialog(final String title, final String speaker, final String text, final List<String> buttons) {
        return ask(title, speaker, text, List.of(), List.of(), 0, 0, buttons).button();
    }

    /** The text without the markers that desktop turns into card previews. */
    private static String plain(final String text) {
        return text == null ? "" : TextHelper.stripPreviewMarkers(text);
    }

    private static String ok() {
        return WebRogue.text("lblOK");
    }

    private static String next() {
        return WebRogue.text("lblContinue");
    }

    @Override
    public void showMessage(final String title, final String text) {
        dialog(title, null, text, List.of(ok()));
    }

    @Override
    public boolean confirmReplaceRun() {
        return dialog(WebRogue.text("lblRogueAbandonCurrentRun"), null, WebRogue.text("lblRogueAbandonForNewRun"),
                List.of(WebRogue.text("lblRogueStartNewRun"), WebRogue.text("lblCancel"))) == 0;
    }

    /** A story is told page by page, and the last page offers the choices if there are any. */
    @Override
    public Pick<NPCEffect> chooseBoon(final NPCContext context, final ChoiceRerollContext rerolls) {
        final List<String> pages = context.flavorTextChunks();
        final List<NPCContext.NPCChoice> offered = context.choices();
        final List<String> reroll = rerolls.remainingRerolls > 0 ? List.of(WebRogue.text("lblWebRogueReroll", rerolls.remainingRerolls)) : List.of();
        for (int i = 0; i < pages.size(); i++) {
            if (i == pages.size() - 1 && !offered.isEmpty()) {
                final List<RogueChoice> choices = new ArrayList<>();
                for (final NPCContext.NPCChoice choice : offered) {
                    final NPCEffect effect = choice.npcEffect();
                    choices.add(new RogueChoice(plain(choice.label()), effect == null ? null : plain(effect.getRawDescription()), true));
                }
                final int answer = ask(context.displayName(), context.displayName(), pages.get(i), choices, List.of(), 0, 0, reroll).button();
                return answer >= offered.size() ? new Pick<>(true, null) : new Pick<>(false, offered.get(answer).npcEffect());
            }
            final List<String> buttons = new ArrayList<>(List.of(next()));
            buttons.addAll(reroll);
            if (dialog(context.displayName(), context.displayName(), pages.get(i), buttons) == 1) {
                return new Pick<>(true, null);
            }
        }
        return new Pick<>(false, null);
    }

    /** Teferi tells the lesson page by page. Skip All Tutorials asks first. */
    @Override
    public void showTutorial(final RogueTutorial tutorial) {
        final RogueMetaProgress progress = RogueMetaProgress.getInstance();
        if (!WebRogue.told(tutorial) || progress.hasSeenTutorial(tutorial)) {
            return;
        }
        progress.markTutorialSeen(tutorial);
        final String skip = WebRogue.text("lblRogueSkipAllTutorials");
        final List<String> pages = tutorial.getMessageChunks();
        for (int i = 0; i < pages.size(); i++) {
            if (dialog(WebRogue.text("lblWebRogueTutorial"), NPC.TEFERI.name, pages.get(i), List.of(next(), skip)) == 1) {
                if (dialog(skip, null, WebRogue.text("lblRogueSkipAllTutorialsConfirm"), List.of(skip, WebRogue.text("lblCancel"))) == 0) {
                    progress.markAllTutorialsSeen();
                    return;
                }
                i--;
            }
        }
    }

    @Override
    public void showResult(final ResultKind kind, final String title, final String text, final List<Section> sections) {
        final StringBuilder all = new StringBuilder(plain(text));
        final List<PaperCard> cards = new ArrayList<>();
        for (final Section section : sections) {
            all.append(all.length() > 0 ? "\n\n" : "").append(plain(section.label()));
            if (section.text() != null && !section.text().isBlank()) {
                all.append("\n").append(plain(section.text()));
            }
            if (section.cards() != null) {
                cards.addAll(section.cards());
            }
        }
        ask(title, null, all.toString(), List.of(), cards, 0, 0, List.of(next()));
    }

    @Override
    public void setRunLoading(final boolean loading) {
        // The page says a step is running whenever one is and nothing is asked
    }

    @Override
    public void mapChanged(final RogueRun run) {
        run.getPath().revealVisible(run);
        rogue.push();
    }

    @Override
    public void runStarted(final RogueRun run) {
        run.getPath().revealVisible(run);
        rogue.push();
    }

    @Override
    public void runEnded() {
        rogue.push();
    }

    /** Cards a result shows, with nothing to pick. */
    void showCards(final String title, final List<PaperCard> cards) {
        ask(title, null, "", List.of(), cards, 0, 0, List.of(next()));
    }

    /** The end of a run that was won: complete it, or go on in Endless Mode where that is open. Answers whether Endless was picked. */
    boolean askEnding(final String title, final boolean endlessOpen) {
        final List<String> buttons = new ArrayList<>(List.of(WebRogue.text("lblRogueCompleteRun")));
        if (endlessOpen) {
            buttons.add(WebRogue.text("lblRogueGoEndless"));
        }
        return dialog(title, null, endlessOpen ? WebRogue.text("lblRogueEndingChoice") : "", buttons) == 1;
    }

    /** Null asks for a reroll, as the reward script reads it. */
    @Override
    public List<PaperCard> show(final String title, final List<PaperCard> cards, final int maxSelections, final String rerollLabel,
            final int rerollCost, final boolean rerollEnabled, final int gold) {
        final List<String> buttons = new ArrayList<>(List.of(WebRogue.text("lblWebRogueTake")));
        if (rerollLabel != null && rerollEnabled) {
            buttons.add(plain(rerollLabel));
        }
        final RogueAnswer answer = ask(title, null, WebRogue.text("lblWebRoguePickUpTo", maxSelections, gold), List.of(), cards, 0, maxSelections, buttons);
        if (answer.button() == 1) {
            return null;
        }
        showTutorial(RogueTutorial.CARD_REWARDS);
        return picked(cards, answer);
    }

    private static List<PaperCard> picked(final List<PaperCard> cards, final RogueAnswer answer) {
        final List<PaperCard> chosen = new ArrayList<>();
        for (final int i : answer.picks()) {
            chosen.add(cards.get(i));
        }
        return chosen;
    }

    /** Asked again until the cards picked are as many as the choice takes. */
    @Override
    public List<PaperCard> chooseCards(final CardChoice choice) {
        final List<PaperCard> shown = choice.shown();
        final String count = choice.min() == choice.max() ? WebRogue.text("lblWebRoguePickExactly", choice.min())
                : WebRogue.text("lblWebRoguePickBetween", choice.min(), choice.max());
        final String text = choice.subtitle() == null || choice.subtitle().isBlank() ? count : choice.subtitle() + "\n" + count;
        while (true) {
            final List<PaperCard> chosen = picked(shown, ask(choice.title(), null, text, List.of(), shown, choice.min(), choice.max(), List.of(ok())));
            if (choice.accepts(chosen)) {
                return chosen;
            }
        }
    }

    @Override
    public Pick<ChestEffect> chooseChest(final List<ChestEffect> loot, final RogueRun run, final ChoiceRerollContext rerolls) {
        final List<RogueChoice> choices = new ArrayList<>();
        for (final ChestEffect effect : loot) {
            choices.add(new RogueChoice(plain(effect.getDisplayName()), plain(effect.getRawDescription()), true));
        }
        final List<String> buttons = new ArrayList<>(List.of(WebRogue.text("lblRogueSkipLoot")));
        if (rerolls.remainingRerolls > 0) {
            buttons.add(WebRogue.text("lblWebRogueReroll", rerolls.remainingRerolls));
        }
        final int answer = ask(WebRogue.text("lblRogueChooseYourLoot"), null, "", choices, List.of(), 0, 0, buttons).button();
        return answer < loot.size() ? new Pick<>(false, loot.get(answer)) : new Pick<>(answer == loot.size() + 1, null);
    }

    @Override
    public Pick<RogueEvent.EventChoice> chooseEvent(final RogueEvent event, final RogueRun run, final ChoiceRerollContext rerolls) {
        final List<RogueEvent.EventChoice> offered = event.getChoices();
        final List<RogueChoice> choices = new ArrayList<>();
        for (final RogueEvent.EventChoice choice : offered) {
            final boolean available = choice.effect().isChoiceAvailable(run);
            final String reason = available ? null : choice.effect().getUnavailableReason(run);
            final String about = plain(choice.effect().getRawDescription());
            choices.add(new RogueChoice(plain(choice.label()), reason == null || reason.isBlank() ? about : about + "\n" + plain(reason), available));
        }
        final List<String> buttons = rerolls.remainingRerolls > 0 ? List.of(WebRogue.text("lblWebRogueReroll", rerolls.remainingRerolls)) : List.<String>of();
        final int answer = ask(event.getDisplayName(), null, event.getRawDescription(), choices, List.of(), 0, 0, buttons).button();
        return answer < offered.size() ? new Pick<>(false, offered.get(answer)) : new Pick<>(true, null);
    }

    @Override
    public SanctumAnswer chooseSanctum(final SanctumOffer offer) {
        final List<SanctumOption> options = offer.options();
        final List<RogueChoice> choices = new ArrayList<>();
        for (final SanctumOption option : options) {
            final String about = plain(option.description());
            choices.add(new RogueChoice(plain(option.label()), option.enabled() || option.disabledReason() == null ? about
                    : about + "\n" + plain(option.disabledReason()), option.enabled() && offer.accepts(option.answer())));
        }
        final int answer = ask(WebRogue.text("lblRogueSanctum"), null, WebRogue.text("lblRogueChooseAction"), choices, List.of(), 0, 0,
                List.of(WebRogue.text("lblSkip"))).button();
        return answer < options.size() ? options.get(answer).answer() : new SanctumAnswer(SanctumAction.SKIP, null);
    }

    /** The bazaar's stalls are not on the web yet: the player is told so and leaves without buying. */
    @Override
    public ShopAnswer shop(final ShopOffer offer) {
        final List<BazaarItem> items = offer.items();
        final List<RogueCard> shown = new ArrayList<>();
        for (final BazaarItem item : items) {
            final PaperCard card = item.card();
            final String tag = switch (item.type()) {
                case CARD -> null;
                case CURIO -> WebRogue.text("lblWebRogueCurio");
                case TRAIT -> WebRogue.text("lblRogueTrait");
                case CARRY_CARD -> item.carryCardType() == null ? null : item.carryCardType().label();
            };
            final String does = item.traitEffect() == null ? null : WebRogue.blankToNull(item.traitEffect().getDescription());
            shown.add(new RogueCard(card.getName(), card.getImageKey(false), item.getPrice(), item.isDiscounted() ? item.getBasePrice() : null, tag, does));
        }
        final List<String> buttons = new ArrayList<>(List.of(WebRogue.text("lblWebRogueBazaarBuy")));
        if (offer.rerollLabel() != null && offer.rerollEnabled()) {
            buttons.add(plain(offer.rerollLabel()));
        }
        // Asked again while the answer is not one the bazaar takes, such as more than the gold pays for
        while (true) {
            final RogueAnswer answer = ask(new RogueQuestion(ids.incrementAndGet(), offer.title() == null ? "" : offer.title(), null,
                    WebRogue.text("lblWebRogueBazaarText", offer.gold()), List.of(), shown, 0, items.size(), buttons, offer.gold()));
            final Set<BazaarItem> bought = new LinkedHashSet<>();
            if (answer.button() == 0) {
                for (final int i : answer.picks()) {
                    bought.add(items.get(i));
                }
            }
            final ShopAnswer reply = new ShopAnswer(answer.button() == 1, bought, offer.tab());
            if (offer.accepts(reply)) {
                return reply;
            }
        }
    }

    @Override
    public void showPlaneboundEffects(final NodePlanebound node, final List<WrathfulEffect> wrathful, final List<CursedEffect> cursed) {
        final Heading heading = RogueDecisions.planeboundEffects(wrathful, cursed);
        final List<RogueChoice> lines = new ArrayList<>();
        for (final WrathfulEffect effect : wrathful) {
            lines.add(new RogueChoice(plain(effect.getDisplayName()), plain(effect.getRawDescription()), false));
        }
        for (final CursedEffect effect : cursed) {
            lines.add(new RogueChoice(plain(effect.getDisplayName()), plain(effect.getRawDescription()), false));
        }
        ask(heading.title(), null, heading.text(), lines, List.of(), 0, 0, List.of(ok()));
    }

    /** Returns once the match has started on the browser's table. */
    @Override
    public void startMatch(final RogueMatch match) {
        if (!match.run().getCarryCards().isEmpty()) {
            showTutorial(RogueTutorial.CARRY_CARDS);
        }
        rogue.battles().start(match);
    }

    // Custom runs, which ask these, are not offered on the web yet

    private static UnsupportedOperationException notYet(final String what) {
        return new UnsupportedOperationException("Rogue Commander on the web cannot yet: " + what);
    }

    @Override
    public List<PaperCard> chooseCommanders() {
        throw notYet("choose commanders");
    }

    @Override
    public int choosePortrait(final PaperCard commander, final int current) {
        throw notYet("choose a portrait");
    }

    @Override
    public <T> List<T> devPick(final String title, final List<T> all, final List<T> current, final int count) {
        return current;
    }
}
