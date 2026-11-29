# Message header cards

Every bot message that isn't a job alert opens with a header card above the text (issue #20). Alerts use the
company's logo card instead (see `scripts/logos/`). Cards are 1200×600 PNGs in `src/main/resources/static/cards/`,
served at `/cards/<name>.png`.

To regenerate them after changing a title, subtitle or icon:

```bash
java -Djava.awt.headless=true scripts/cards/OnboardingCards.java src/main/resources/static/cards
```

- Each card has the EarlyBird mark and a soft tile with a line icon. The icons are drawn in code, so there's no
  third-party artwork to license. Each card also has a title and a subtitle. The five setup steps add a progress bar.
- The script uses Segoe UI and Segoe UI Semibold, like the logo cards, so run it on Windows.
- Telegram caches each preview URL. After changing cards, bump the card version in the bot so users see the new
  ones.

## The bot's profile

What people see before they press Start (issue #41). A second argument also renders the bot's profile photo and the
picture for an empty chat, from the same sunrise mark as the cards:

```bash
java -Djava.awt.headless=true scripts/cards/OnboardingCards.java src/main/resources/static/cards docs/brand
```

| What | Where it comes from | How it's applied |
|---|---|---|
| Profile photo | `docs/brand/avatar.jpg` (640×640 JPEG) | `python -I scripts/cards/set_bot_photo.py <env file> docs/brand/avatar.jpg`. It reads only `TELEGRAM_BOT_TOKEN` from the env file. Run it only when the photo changes, because every upload adds to the bot's photo history. |
| Empty-chat picture | `docs/brand/description.png` (1280×720) | In @BotFather: `/mybots` → the bot → Edit Bot → Edit Description Picture. The Bot API can't set it. |
| Short description, description | `Texts.botShortDescription()` and `Texts.botDescription()` | The app publishes them at startup with the command menu, only when they differ from Telegram's copy. Limits: 120 and 512 characters of plain text, which `BotProfileTest` checks. |

The description only shows in an empty chat. To see it on a bot you've already used, delete the chat and open the
bot again.
