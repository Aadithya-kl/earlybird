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
