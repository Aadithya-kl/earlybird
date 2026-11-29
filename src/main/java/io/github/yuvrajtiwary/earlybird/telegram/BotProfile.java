package io.github.yuvrajtiwary.earlybird.telegram;

import io.github.yuvrajtiwary.earlybird.telegram.api.TelegramApi;
import io.github.yuvrajtiwary.earlybird.telegram.api.TelegramException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What people see before they press Start (issue #41): the "/" menu, the short description on the bot's profile and
 * under shared links, and the description in an empty chat. Published from {@link Texts} at startup, so the copy is
 * reviewed like code and the dev bot shows the same. The profile photo is set with
 * {@code scripts/cards/set_bot_photo.py} when it changes instead: re-uploading the same image on every start would
 * only cost traffic.
 */
final class BotProfile {

    private static final Logger log = LoggerFactory.getLogger(BotProfile.class);

    /** Telegram's limits for setMyDescription and setMyShortDescription. */
    static final int MAX_DESCRIPTION = 512, MAX_SHORT_DESCRIPTION = 120;

    private BotProfile() {}

    /**
     * Sends the menu, and each description only when it differs from what Telegram has, so a restart costs two reads
     * rather than two writes. Never throws: the bot works without them, and the next start tries again.
     */
    static void publish(TelegramApi api) {
        try {
            api.setMyCommands(Commands.MENU);
            if (!Texts.botShortDescription().equals(api.getMyShortDescription())) {
                api.setMyShortDescription(Texts.botShortDescription());
            }
            if (!Texts.botDescription().equals(api.getMyDescription())) {
                api.setMyDescription(Texts.botDescription());
            }
        } catch (TelegramException e) {
            log.warn("Telegram: could not publish the menu and descriptions: {}", e.getMessage());
        }
    }
}
