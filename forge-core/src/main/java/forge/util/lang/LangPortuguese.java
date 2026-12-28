package forge.util.lang;

import forge.util.Lang;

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
        return PortugueseTargets.translate(prompt);
    }

}
