package forge.util.lang;

import forge.util.Lang;
import forge.util.TextTranslation;

public class LangPortuguese extends Lang {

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
        final String written = TextTranslation.translate(prompt);
        return written.equals(prompt) ? PortugueseTargets.translate(prompt) : written;
    }

    @Override
    public String translateCostDescription(final String description) {
        final String described = PortugueseTargets.describe(description);
        return described.equals(description) ? TextTranslation.translate(description) : described;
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
