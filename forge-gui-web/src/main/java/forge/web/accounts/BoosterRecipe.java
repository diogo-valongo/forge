package forge.web.accounts;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import forge.StaticData;
import forge.card.PrintSheet;
import forge.item.PaperCard;
import forge.item.generation.BoosterGenerator;
import forge.util.IHasForgeLog;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A booster made the way Wizards of the Coast describes it (Forja-Mágica), for the boosters Forge's edition files cannot describe, such
 * as Set and Collector Boosters. A recipe is a JSON file in /boosters/CODE/TYPE.json on the class path. Its layout follows the booster
 * files of github.com/taw/magic-search-engine (MIT), from which the slots and odds are ported, with each sheet's cards written as a
 * Forge print sheet expression instead of a search query:
 *
 * <ul>
 * <li>"pack" maps each sheet to how many cards it gives, or names a slot whose value is a list of alternatives: each alternative maps
 * sheets to counts and has a "chance", its weight among the alternatives.</li>
 * <li>"sheets" defines the sheets. Sheets it does not define come from /boosters/common.json. A sheet is a Forge expression, or an
 * object with "cards" (an expression or a list of them), "use" (another sheet), "any" (subsheets weighted by "chance", per sheet,
 * or "rate", per card), or "withTreatment" ("base" and "treatment" name two sheets: a base card that has a treated version, such as
 * a showcase one, is drawn as that version a third of the time, as taw's "with_showcase" sheets do; "weights" changes the 1, 2, 3 of a treated card,
 * a base card with one and a card without one). "foil": true makes the cards foil, and "duplicates": true lets a pack draw a card twice.</li>
 * <li>{set} in an expression stands for the edition's code, "sheet:EDITION:CODE" the cards of a print sheet of
 * /boosters/print_sheets.json (such as sheet:PLST:ZNR, The List in Zendikar Rising boosters),
 * and "q:..." is a small search (see query).</li>
 * </ul>
 */
public final class BoosterRecipe implements IHasForgeLog {
    private static final Map<String, BoosterRecipe> LOADED = new ConcurrentHashMap<>();
    private static final BoosterRecipe NONE = new BoosterRecipe(null, null, null);
    private static volatile JsonObject common;

    private final String code;
    private final JsonObject pack;
    private final Map<String, Sheet> sheets = new HashMap<>();
    private final JsonObject defined;
    /** Expressions of this recipe that gave no cards, for tests: a recipe may name a Booster Fun section an edition lacks. */
    final Set<String> emptyExpressions = new java.util.TreeSet<>();

    private BoosterRecipe(final String code, final JsonObject pack, final JsonObject defined) {
        this.code = code;
        this.pack = pack;
        this.defined = defined;
    }

    /** The recipe of an edition's booster of a type, or null when there is none. */
    public static BoosterRecipe of(final String code, final String type) {
        final BoosterRecipe r = LOADED.computeIfAbsent(code + "/" + type, k -> {
            final JsonObject json = read("/boosters/" + code + "/" + type + ".json");
            if (json == null || !json.has("pack")) {
                return NONE;
            }
            return new BoosterRecipe(code, json.getAsJsonObject("pack"), json.has("sheets") ? json.getAsJsonObject("sheets") : new JsonObject());
        });
        return r == NONE ? null : r;
    }

    private static JsonObject read(final String path) {
        try (InputStream in = BoosterRecipe.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(r).getAsJsonObject();
            }
        } catch (final IOException | RuntimeException e) {
            netLog.error(e, "Could not read the booster recipe {}", path);
            return null;
        }
    }

    private static JsonObject common() {
        JsonObject c = common;
        if (c == null) {
            c = read("/boosters/common.json");
            common = c = c == null ? new JsonObject() : c;
        }
        return c;
    }

    /** A new pack, in the order of the recipe's slots. */
    public List<PaperCard> open(final Random random) {
        final List<PaperCard> out = new ArrayList<>();
        final Map<String, Set<PaperCard>> taken = new HashMap<>();
        for (final Map.Entry<String, JsonElement> slot : pack.entrySet()) {
            if (slot.getValue().isJsonArray()) {
                final JsonObject chosen = pickByChance(slot.getValue().getAsJsonArray(), random);
                for (final Map.Entry<String, JsonElement> e : chosen.entrySet()) {
                    if (!"chance".equals(e.getKey())) {
                        draw(e.getKey(), e.getValue().getAsInt(), random, taken, out);
                    }
                }
            } else {
                draw(slot.getKey(), slot.getValue().getAsInt(), random, taken, out);
            }
        }
        return out;
    }

    /** Builds every sheet the recipe defines, for tests. */
    void buildAll() {
        for (final String name : defined.keySet()) {
            if (!name.startsWith("_")) {
                sheet(name);
            }
        }
        slotSheets().forEach(this::sheet);
    }

    /** The sheets the pack's slots draw from, for tests. */
    List<String> slotSheets() {
        final List<String> out = new ArrayList<>();
        for (final Map.Entry<String, JsonElement> slot : pack.entrySet()) {
            if (slot.getValue().isJsonArray()) {
                for (final JsonElement o : slot.getValue().getAsJsonArray()) {
                    o.getAsJsonObject().keySet().stream().filter(k -> !"chance".equals(k) && !out.contains(k)).forEach(out::add);
                }
            } else if (!out.contains(slot.getKey())) {
                out.add(slot.getKey());
            }
        }
        return out;
    }

    private void draw(final String name, final int count, final Random random, final Map<String, Set<PaperCard>> taken, final List<PaperCard> out) {
        final Sheet sheet = sheet(name);
        final Set<PaperCard> seen = taken.computeIfAbsent(name, k -> new HashSet<>());
        for (int i = 0; i < count; i++) {
            PaperCard c = null;
            // A pack has no card twice from one sheet, unless the sheet allows it or is too small
            for (int tries = 0; tries < 30; tries++) {
                c = sheet.draw(random, false);
                if (c == null || sheet.duplicates() || seen.add(c)) {
                    break;
                }
            }
            if (c != null) {
                out.add(c);
            }
        }
    }

    private static JsonObject pickByChance(final JsonArray options, final Random random) {
        double total = 0;
        for (final JsonElement o : options) {
            total += weight(o.getAsJsonObject(), "chance");
        }
        double at = random.nextDouble() * total;
        for (final JsonElement o : options) {
            at -= weight(o.getAsJsonObject(), "chance");
            if (at < 0) {
                return o.getAsJsonObject();
            }
        }
        return options.get(options.size() - 1).getAsJsonObject();
    }

    private static double weight(final JsonObject o, final String key) {
        return o.has(key) ? o.get(key).getAsDouble() : 1;
    }

    /** A named sheet, from this recipe or from common.json. */
    Sheet sheet(final String name) {
        Sheet s = sheets.get(name);
        if (s == null) {
            final JsonElement def = defined.has(name) ? defined.get(name) : common().get(name);
            if (def == null) {
                throw new IllegalArgumentException("The booster recipe of " + code + " has no sheet " + name);
            }
            s = build(def);
            sheets.put(name, s);
        }
        return s;
    }

    private Sheet build(final JsonElement def) {
        if (def.isJsonPrimitive()) {
            return new Cards(cards(List.of(def.getAsString())), false, null);
        }
        final JsonObject o = def.getAsJsonObject();
        final Boolean foil = o.has("foil") ? o.get("foil").getAsBoolean() : null;
        final boolean dup = o.has("duplicates") && o.get("duplicates").getAsBoolean();
        if (o.has("use")) {
            return new Finish(sheet(o.get("use").getAsString()), foil);
        }
        if (o.has("cards")) {
            return new Cards(cards(exprs(o.get("cards"))), dup, foil);
        }
        if (o.has("withTreatment")) {
            final JsonObject w = o.getAsJsonObject("withTreatment");
            final List<PaperCard> base = sheet(w.get("base").getAsString()).cards();
            final Set<String> baseNames = new HashSet<>();
            base.forEach(c -> baseNames.add(c.getName()));
            // Only versions of the base sheet's cards: a treated card printed only for other products stays out
            final List<PaperCard> treated = sheet(w.get("treatment").getAsString()).cards().stream()
                    .filter(c -> baseNames.contains(c.getName())).toList();
            final Set<String> names = new HashSet<>();
            treated.forEach(c -> names.add(c.getName()));
            final List<PaperCard> has = base.stream().filter(c -> names.contains(c.getName())).toList();
            final List<PaperCard> hasNot = base.stream().filter(c -> !names.contains(c.getName())).toList();
            return new Any(List.of(new Cards(treated, false, null), new Cards(has, false, null), new Cards(hasNot, false, null)),
                    weights(w), true, foil);
        }
        if (o.has("any")) {
            final JsonArray subs = o.getAsJsonArray("any");
            final List<Sheet> parts = new ArrayList<>();
            final double[] w = new double[subs.size()];
            boolean rate = false;
            for (int i = 0; i < subs.size(); i++) {
                final JsonObject sub = subs.get(i).getAsJsonObject();
                rate |= sub.has("rate");
                w[i] = sub.has("rate") ? sub.get("rate").getAsDouble() : weight(sub, "chance");
                parts.add(build(sub));
            }
            return new Any(parts, w, rate, foil);
        }
        throw new IllegalArgumentException("A sheet of the booster recipe of " + code + " has no cards: " + o);
    }

    /** The weights of a treated card, its base card that has one and a card that has none: 1, 2 and 3 unless "weights" says. */
    private static double[] weights(final JsonObject withTreatment) {
        if (!withTreatment.has("weights")) {
            return new double[] { 1, 2, 3 };
        }
        final JsonArray a = withTreatment.getAsJsonArray("weights");
        return new double[] { a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble() };
    }

    private static List<String> exprs(final JsonElement e) {
        final List<String> out = new ArrayList<>();
        if (e.isJsonArray()) {
            e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
        } else {
            out.add(e.getAsString());
        }
        return out;
    }

    private static final Map<String, List<PaperCard>> RESOLVED = new ConcurrentHashMap<>();

    /** The cards of Forge expressions, together. An expression naming a print sheet Forge lacks gives no cards. */
    private List<PaperCard> cards(final List<String> exprs) {
        final List<PaperCard> out = new ArrayList<>();
        for (final String raw : exprs) {
            final String expr = raw.replace("{set}", code);
            final List<PaperCard> got = RESOLVED.computeIfAbsent(expr, e -> {
                if (e.startsWith(PRINT_SHEET)) {
                    return printSheet(e.substring(PRINT_SHEET.length()));
                }
                if (e.startsWith(QUERY)) {
                    return query(e.substring(QUERY.length()));
                }
                try {
                    final PrintSheet ps = BoosterGenerator.makeSheet(e, StaticData.instance().getCommonCards().getAllCards());
                    return List.copyOf(ps.toFlatList());
                } catch (final RuntimeException ex) {
                    netLog.warn("Booster recipe sheet {} has no cards: {}", e, ex.getMessage());
                    return List.of();
                }
            });
            if (got.isEmpty()) {
                emptyExpressions.add(expr);
            }
            out.addAll(got);
        }
        return out;
    }

    private static final String PRINT_SHEET = "sheet:";
    private static volatile JsonObject printSheets;

    /**
     * The cards of a print sheet of /boosters/print_sheets.json, which says by collector number which cards of an edition such as
     * The List (PLST) a booster could hold: "sheet:PLST:ZNR" are the cards of The List in Zendikar Rising boosters.
     */
    private static List<PaperCard> printSheet(final String spec) {
        JsonObject all = printSheets;
        if (all == null) {
            all = read("/boosters/print_sheets.json");
            printSheets = all = all == null ? new JsonObject() : all;
        }
        final String[] parts = spec.split(":", 2);
        final JsonObject edition = all.has(parts[0]) ? all.getAsJsonObject(parts[0]) : null;
        if (edition == null || parts.length < 2 || !edition.has(parts[1])) {
            return List.of();
        }
        final Set<String> numbers = new HashSet<>();
        edition.getAsJsonArray(parts[1]).forEach(n -> numbers.add(n.getAsString()));
        final List<PaperCard> out = new ArrayList<>();
        for (final PaperCard c : StaticData.instance().getCommonCards().getAllCards()) {
            if (parts[0].equals(c.getEdition()) && numbers.contains(c.getCollectorNumber())) {
                out.add(c);
            }
        }
        return List.copyOf(out);
    }

    private static final String QUERY = "q:";

    /**
     * The cards of a small search, for what Forge's expressions cannot say, such as a range of collector numbers. Words, all of
     * which a card must match: e:CODE (its edition, required), r:LETTERS (rarities among b(asic land) c u r m s(pecial)),
     * n:FROM-TO, n:&lt;=N or n:&gt;=N (the number its collector number starts with), in:SECTION (the section of the edition file
     * it is in, _ for a space, as in in:extended_art, or one of several, as in in:showcase,borderless), t:WORD (its type line has WORD), name:NAME (_ for a space), dfc. A word starting with - must not match.
     */
    static List<PaperCard> query(final String q) {
        final List<java.util.function.Predicate<PaperCard>> tests = new ArrayList<>();
        String code = null;
        for (final String raw : q.trim().split("\\s+")) {
            final boolean not = raw.startsWith("-");
            final String w = not ? raw.substring(1) : raw;
            java.util.function.Predicate<PaperCard> t;
            if (w.startsWith("e:")) {
                code = w.substring(2);
                continue;
            } else if (w.startsWith("r:")) {
                final String letters = w.substring(2);
                t = c -> letters.indexOf(rarityLetter(c.getRarity())) >= 0;
            } else if (w.startsWith("n:")) {
                final String range = w.substring(2);
                final int from;
                final int to;
                if (range.startsWith("<=")) {
                    from = 0;
                    to = Integer.parseInt(range.substring(2));
                } else if (range.startsWith(">=")) {
                    from = Integer.parseInt(range.substring(2));
                    to = Integer.MAX_VALUE;
                } else {
                    final String[] ab = range.split("-");
                    from = Integer.parseInt(ab[0]);
                    to = Integer.parseInt(ab[ab.length - 1]);
                }
                t = c -> {
                    final int n = number(c.getCollectorNumber());
                    return n >= from && n <= to;
                };
            } else if (w.startsWith("in:")) {
                final List<String> sections = List.of(w.substring(3).replace('_', ' ').toLowerCase(java.util.Locale.ROOT).split(","));
                t = c -> {
                    final forge.card.CardEdition ed = StaticData.instance().getEditions().get(c.getEdition());
                    final String section = ed == null ? null : ed.getSectionForCollectorNumber(c.getCollectorNumber());
                    return section != null && sections.contains(section.toLowerCase(java.util.Locale.ROOT));
                };
            } else if (w.startsWith("t:")) {
                final String word = w.substring(2).toLowerCase(java.util.Locale.ROOT);
                t = c -> c.getRules().getType().toString().toLowerCase(java.util.Locale.ROOT).contains(word);
            } else if (w.startsWith("name:")) {
                final String name = w.substring(5).replace('_', ' ');
                t = c -> c.getName().equalsIgnoreCase(name);
            } else if ("dfc".equals(w)) {
                t = c -> forge.card.CardSplitType.DUAL_FACED_CARDS.contains(c.getRules().getSplitType());
            } else {
                throw new IllegalArgumentException("Unknown word " + raw + " in booster query " + q);
            }
            tests.add(not ? t.negate() : t);
        }
        if (code == null) {
            throw new IllegalArgumentException("A booster query needs e:CODE: " + q);
        }
        final String edition = code;
        final List<PaperCard> out = new ArrayList<>();
        for (final PaperCard c : StaticData.instance().getCommonCards().getAllCards()) {
            if (edition.equals(c.getEdition()) && tests.stream().allMatch(t -> t.test(c))) {
                out.add(c);
            }
        }
        return List.copyOf(out);
    }

    private static char rarityLetter(final forge.card.CardRarity r) {
        return switch (r) {
            case BasicLand -> 'b';
            case Common -> 'c';
            case Uncommon -> 'u';
            case Rare -> 'r';
            case MythicRare -> 'm';
            case Special -> 's';
            default -> '?';
        };
    }

    /** The number a collector number starts with, or -1. */
    private static int number(final String collectorNumber) {
        int n = 0;
        int i = 0;
        while (collectorNumber != null && i < collectorNumber.length() && Character.isDigit(collectorNumber.charAt(i))) {
            n = n * 10 + collectorNumber.charAt(i++) - '0';
        }
        return i == 0 ? -1 : n;
    }

    /**
     * Where a pack's card comes from. size is how many cards the sheet holds, and weight is the sum of its cards' weights, which a
     * "rate" multiplies.
     */
    interface Sheet {
        PaperCard draw(Random random, boolean foil);

        int size();

        default double weight() {
            return size();
        }

        /** Every card the sheet can give, once each. */
        List<PaperCard> cards();

        default boolean duplicates() {
            return false;
        }
    }

    private record Cards(List<PaperCard> list, boolean duplicates, Boolean foil) implements Sheet {
        @Override
        public PaperCard draw(final Random random, final boolean foiled) {
            if (list.isEmpty()) {
                return null;
            }
            final PaperCard c = list.get(random.nextInt(list.size()));
            final boolean f = foil != null ? foil : foiled;
            return f ? c.getFoiled() : c;
        }

        @Override
        public int size() {
            return list.size();
        }

        @Override
        public List<PaperCard> cards() {
            return list.stream().distinct().toList();
        }
    }

    private record Finish(Sheet inner, Boolean foil) implements Sheet {
        @Override
        public PaperCard draw(final Random random, final boolean foiled) {
            return inner.draw(random, foil != null ? foil : foiled);
        }

        @Override
        public int size() {
            return inner.size();
        }

        @Override
        public double weight() {
            return inner.weight();
        }

        @Override
        public List<PaperCard> cards() {
            return inner.cards();
        }

        @Override
        public boolean duplicates() {
            return inner.duplicates();
        }
    }

    /** Subsheets weighted per sheet (chance) or per card (rate times the subsheet's weight). An empty subsheet is never drawn. */
    private record Any(List<Sheet> parts, double[] weights, boolean perCard, Boolean foil) implements Sheet {
        @Override
        public PaperCard draw(final Random random, final boolean foiled) {
            final boolean f = foil != null ? foil : foiled;
            double total = 0;
            final double[] w = new double[parts.size()];
            for (int i = 0; i < w.length; i++) {
                final Sheet p = parts.get(i);
                w[i] = p.size() == 0 ? 0 : perCard ? weights[i] * p.weight() : weights[i];
                total += w[i];
            }
            if (total <= 0) {
                return null;
            }
            double at = random.nextDouble() * total;
            for (int i = 0; i < w.length; i++) {
                at -= w[i];
                if (at < 0 && w[i] > 0) {
                    return parts.get(i).draw(random, f);
                }
            }
            return null;
        }

        @Override
        public int size() {
            return parts.stream().mapToInt(Sheet::size).sum();
        }

        @Override
        public double weight() {
            if (!perCard) {
                return size();
            }
            double total = 0;
            for (int i = 0; i < weights.length; i++) {
                total += weights[i] * parts.get(i).weight();
            }
            return total;
        }

        @Override
        public List<PaperCard> cards() {
            return parts.stream().flatMap(p -> p.cards().stream()).distinct().toList();
        }
    }
}
