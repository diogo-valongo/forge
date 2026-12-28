package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.ImageKeys;
import forge.StaticData;
import forge.card.CardRules;
import forge.card.ICardFace;
import forge.item.PaperCard;
import forge.web.protocol.MessageJson;
import org.apache.commons.lang3.StringUtils;

import java.nio.charset.StandardCharsets;

/** The printed rules of a card outside a match, where the page knows only its picture. The preview explains the keywords in them (glossary.ts). */
final class PrintedRules {
    private PrintedRules() {
    }

    /** {names, text} for the card an image key names. Both are empty for a picture that is not a card's, such as a token's. */
    static byte[] json(final String imageKey) {
        final JsonArray names = new JsonArray();
        final StringBuilder text = new StringBuilder();
        final CardRules rules = rules(imageKey);
        if (rules != null) {
            for (final ICardFace face : new ICardFace[] {rules.getMainPart(), rules.getOtherPart()}) {
                if (face != null) {
                    names.add(face.getName());
                    // A card script writes a line break as the two characters \\n
                    text.append(StringUtils.defaultString(face.getOracleText()).replace("\\n", "\n")).append('\n');
                }
            }
        }
        final JsonObject out = new JsonObject();
        out.add("names", names);
        out.addProperty("text", text.toString().trim());
        return MessageJson.WRITER.toJson(out).getBytes(StandardCharsets.UTF_8);
    }

    private static CardRules rules(final String imageKey) {
        if (!imageKey.startsWith(ImageKeys.CARD_PREFIX)) {
            return null;
        }
        final String card = StringUtils.removeEnd(imageKey.substring(ImageKeys.CARD_PREFIX.length()), ImageKeys.BACKFACE_POSTFIX);
        if (card.isEmpty()) {
            return null;
        }
        final PaperCard common = StaticData.instance().getCommonCards().getCard(card);
        final PaperCard found = common != null ? common : StaticData.instance().getVariantCards().getCard(card);
        return found == null ? null : found.getRules();
    }
}
