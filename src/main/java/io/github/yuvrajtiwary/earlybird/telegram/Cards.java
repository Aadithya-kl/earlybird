package io.github.yuvrajtiwary.earlybird.telegram;

/**
 * Header cards shown above the bot's own messages (issue #20), the way alerts show the company's logo card. The
 * PNGs live in {@code static/cards/} (rendered by {@code scripts/cards/OnboardingCards.java}) and reach Telegram as a
 * large link preview above the text.
 *
 * <p>Cards go on the main screens: welcome, the setup step in progress, "all set", skills, preferences, /jobs,
 * /stats, /help and the evening digest. During setup each step's card replaces the last in one message (issue #45).
 * Short notices stay plain text.
 */
public final class Cards {

    /**
     * Bump when any PNG changes: Telegram caches each preview URL, so a new URL is the only way to refresh it.
     * 2: the alpenglow look (issue #47).
     */
    static final int VERSION = 2;

    public enum Card {
        WELCOME("welcome"),
        ROLES("step-1-roles"),
        LOCATIONS("step-2-locations"),
        EXPERIENCE("step-3-experience"),
        INTERNSHIPS("step-4-internships"),
        RESUME("step-5-resume"),
        ALL_SET("all-set"),
        SKILLS("skills"),
        PREFS("prefs"),
        JOBS("jobs"),
        DIGEST("digest"),
        STATS("stats"),
        HELP("help");

        private final String file;

        Card(String file) {
            this.file = file;
        }

        /** The file name under {@code static/cards/}. */
        public String file() {
            return file + ".png";
        }
    }

    private final String baseUrl;

    /** @param publicBaseUrl where the app is reachable from the internet; Telegram fetches the cards from there */
    public Cards(String publicBaseUrl) {
        this.baseUrl = publicBaseUrl.replaceAll("/+$", "") + "/cards/";
    }

    public String url(Card card) {
        return baseUrl + card.file() + "?v=" + VERSION;
    }
}
