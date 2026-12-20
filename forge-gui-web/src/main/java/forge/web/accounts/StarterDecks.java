package forge.web.accounts;

import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forge.util.FileSection;
import forge.util.IHasForgeLog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The decks an account may start with (Forja-Mágica): MTG Arena's five decks of one colour, from its Arena Beginner Set. A new account
 * picks one, and its cards become the account's first collection.
 */
public final class StarterDecks implements IHasForgeLog {
    public static final List<String> COLORS = List.of("W", "U", "B", "R", "G");

    private StarterDecks() {
    }

    /** The starting deck of a colour, or null for anything but W, U, B, R or G. */
    public static Deck of(final String color) {
        if (!COLORS.contains(color)) {
            return null;
        }
        try (InputStream in = StarterDecks.class.getResourceAsStream("/starter/" + color + ".dck")) {
            if (in == null) {
                return null;
            }
            final List<String> lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList();
            return DeckSerializer.fromSections(FileSection.parseSections(lines));
        } catch (final IOException | RuntimeException e) {
            netLog.error(e, "Could not read the starting deck {}", color);
            return null;
        }
    }
}
