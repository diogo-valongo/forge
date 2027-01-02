package forge.util.lang;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import forge.util.Lang;
import forge.util.Localizer;
import forge.util.TextTranslation;

public class LangPortuguese extends Lang {
    /** The question for a cost that a keyword adds, such as "Pay for Offspring? {2}" and "Choose amount for Squad: {2}". */
    private static final Pattern KEYWORD_COST = Pattern.compile("(Pay for|Choose [Aa]mount for) ([^?:]+)([?:] )(.+)");

    private static final Pattern TYPE_CYCLING = Pattern.compile("(Basic )?(\\p{L}+)cycling(.*)");

    /** A keyword's name, and then its number or cost if it has one: "Ward—Pay 3 life". */
    private static final Pattern KEYWORD_TITLE = Pattern.compile("([A-Za-z]+(?:[' -][A-Za-z]+)*?)(?:( ?— ?| )([\\dX{].*|(?<=—).+))?");

    @Override
    public String getOrdinal(final int position) {
        return position + "º";
    }

    /** The owner comes after the thing owned ("mão de Ana"), so pt-BR texts put this after the noun. */
    @Override
    public String getPossesive(final String name) {
        return "de " + name;
    }

    @Override
    public String getPossessedObject(final String owner, final String object) {
        return object.isEmpty() ? getPossesive(owner) : object + " " + getPossesive(owner);
    }

    @Override
    public String translateTargetPrompt(final String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return prompt;
        }
        // The prompts that their parts do not make up are written out in texts-pt-BR.txt
        final Matcher keyword = KEYWORD_COST.matcher(prompt);
        if (keyword.matches()) {
            return (keyword.group(1).startsWith("Pay") ? "Pagar " : "Escolha quantas vezes pagar ") + translateKeyword(keyword.group(2)) + keyword.group(3)
                    + translateCostDescription(keyword.group(4));
        }
        final String written = TextTranslation.translate(prompt);
        return written.equals(prompt) ? PortugueseTargets.translate(prompt) : written;
    }

    @Override
    public String translateCostDescription(final String description) {
        final String paid = PortugueseCosts.translate(description);
        if (paid != null) {
            return paid;
        }
        final String described = PortugueseTargets.describe(description);
        final String translated = described.equals(description) ? TextTranslation.translate(description) : described;
        final String worded = translated.equals(description) ? PortugueseRules.translate(description, List.of(), null) : null;
        return worded == null ? translated : worded;
    }

    @Override
    public String translateType(final String line) {
        return PortugueseTargets.typeLine(line);
    }

    @Override
    public String translateNote(final String line) {
        return PortugueseNotes.translate(line);
    }

    @Override
    public String translateCounter(final String name) {
        final String translated = PortugueseEffects.counter(name).replaceFirst("^de ", "");
        return translated.equals(name) ? name : translated.substring(0, 1).toUpperCase(Locale.ROOT) + translated.substring(1);
    }

    @Override
    public String translateKeyword(final String title) {
        final String translated = PortugueseEffects.keyword(title);
        if (!translated.equals(title)) {
            return translated.substring(0, 1).toUpperCase(Locale.ROOT) + translated.substring(1);
        }
        if (title.startsWith("Partner with ")) {
            return "Parceiro de " + title.substring("Partner with ".length());
        }
        final Matcher cycling = TYPE_CYCLING.matcher(title);
        final String land = cycling.matches() ? PortugueseTargets.type(cycling.group(2)) : null;
        if (land != null) {
            return "Reciclar " + land.toLowerCase(Locale.ROOT) + (cycling.group(1) == null ? "" : " básico") + cycling.group(3);
        }
        final Matcher parts = KEYWORD_TITLE.matcher(title);
        if (parts.matches()) {
            // The page explains each keyword in a text that starts with its name
            final StringBuilder key = new StringBuilder("lblWebKw");
            for (final String word : parts.group(1).replace("'", "").split("[^A-Za-z]+")) {
                key.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
            }
            final String explained = Localizer.getInstance().getMessageorUseDefault(key.toString(), "");
            if (explained.contains(": ")) {
                final String paid = parts.group(3) == null ? "" : parts.group(2) + translateCostDescription(parts.group(3));
                return explained.substring(0, explained.indexOf(": ")) + paid;
            }
        }
        final String worded = PortugueseRules.translate(title, List.of(), null);
        return worded == null ? title : worded;
    }

    @Override
    public String translateRules(final String text, final List<String> names, final String shown) {
        return PortugueseRules.translate(text, names, shown);
    }

    @Override
    public String translateEffect(final String description) {
        return PortugueseEffects.translate(description);
    }

    @Override
    public String getTokenName(final String english, final String types, final String token) {
        return "Ficha de " + PortugueseEffects.typed(english);
    }

}
