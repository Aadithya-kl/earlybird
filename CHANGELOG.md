# Changelog

All notable changes to EarlyBird are listed here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and the project uses [Semantic Versioning](https://semver.org/):

- **Major:** a change that breaks existing users or operators, for example a configuration variable that has to be
  renamed.
- **Minor:** a new feature.
- **Patch:** a fix.

The version lives in `pom.xml` (`<revision>`). When a new version reaches production, the deploy workflow publishes
it as a [GitHub Release](https://github.com/yuvrajtiwary-bitmesraece/earlybird/releases) with this file's section
for it. See [CONTRIBUTING.md](CONTRIBUTING.md#versions-and-the-changelog).

## [Unreleased]

### Added
- `/status` shows the running version and links the short commit hash to GitHub when build metadata is available
  ([#26](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/26)).

### Fixed
- Jobs in Indian cities the tagger already knew, such as Lucknow, Thane and Secunderabad (and Bombay, Madras and
  Calcutta), now count as India for nightly catch-up, hot boards and board discovery too. Both use one list of names
  ([#33](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/33)).

## [1.3.0] - 2026-11-30

### Added
- Limits that keep the free-tier service up as traffic grows ([#56](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/56)):
  - per-address and daily limits on the website, API and images;
  - year-long caching for versioned images;
  - resumes read one at a time;
  - at most `NEW_USERS_PER_HOUR` new users an hour.
- Crash visibility ([#54](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/54)):
  - the admin is told when the app restarted after dying without a clean shutdown;
  - `/actuator/prometheus`, behind `METRICS_TOKEN`, shows memory (including resident memory), garbage collection
    and uptime.
- The bot has a profile photo, a short description for its profile page and shared links, and a description in an
  empty chat, so it no longer looks blank before Start
  ([#41](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/41)).

### Changed
- A new look ([#47](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/47)):
  - a new logo: a bird crossing the sun as it rises behind snowy peaks, mirrored in a still lake;
  - navy, cloud grey and alpenglow pink instead of orange;
  - every card a dawn sky with its content on frosted glass, and the question or point as its title, so each card
    reads on its own;
  - setup texts no longer repeat their card's question.
- Setup happens in one message ([#45](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/45)):
  - `/start` sends a welcome card with a single "Set up my alerts" button;
  - each step then replaces the last in place, with its card and progress bar, the answers so far and « Back from step 2;
  - skipping the resume turns the message into "all set", which now says whether open jobs that already match are
    on their way;
  - "Reading your resume…" turns into the result.
- The welcome message says "hundreds of tech companies" instead of a count that had gone out of date.

### Fixed
- The process stays inside Render's 512 MB: the heap is capped at 40% of memory (was 60%), native buffers at 64 MB,
  and glibc uses at most 2 malloc arenas. Before, the heap could grow until Render killed the container without
  a word ([#63](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/63)).
- A deploy no longer fails when Maven Central rate-limits the image build: each Maven step in the Dockerfile tries
  again after 30, 60 and 120 seconds ([#49](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/49)).
- Ticks left `running` when the process died are marked `failed` after 10 minutes, so tick history and the
  failed-ticks alert see them ([#7](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/7)).
- Jobs asking for 2+ years no longer reach people with under a year
  ([#50](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/50)):
  - a requirement stated late in a long posting reaches the tagger, and is read from the text if the model misses
    it;
  - a stated minimum now decides even when a posting is also tagged fresher-friendly.
- Locations such as "Indianapolis, IN" and "Indiana, United States" no longer count as India, so nightly catch-up
  doesn't spend Gemini calls on them and they don't make a board's checks more frequent
  ([#24](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/24); thanks @Aadithya-kl).

## [1.2.0] - 2026-11-29

### Added
- Board discovery ([#28](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/28)):
  - `--discover-boards` finds companies with open tech jobs in India in the Common Crawl URL index and checks them against the platforms' public APIs;
  - a monthly workflow proposes them, with logo cards, in a pull request;
  - the app loads `discovered-boards.csv` next to the seed list.

### Changed
- A tick takes on at most 20 boards that were never checked, so hundreds of new boards spread over a few hours instead of flooding one tick.

## [1.1.0] - 2026-11-29

### Added
- Header cards above the bot's main screens: welcome, each setup step (with a progress bar), all set, skills,
  `/prefs`, `/jobs`, `/stats`, `/help` and the evening digest
  ([#20](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/20)).
- Versioned releases. Every production deploy is listed under GitHub's Deployments and checked against
  `/actuator/info`, which now shows the version and commit
  ([#22](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/22)).
- Contributor guide, code of conduct, security policy, issue and pull request templates, and Dependabot
  ([#22](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/22)).

### Changed
- An answered setup step and a skipped resume step shrink to one line, so cards don't stack up at the end of setup.

## [1.0.0] - 2026-11-29

The first production release, live since 27 November 2026 on Render.

### Added
- **Job sources:** Greenhouse, Lever, Ashby and Keka. 342 companies that hire in India, checked with ETags where the
  platform supports them, with a baseline rule so jobs already open on a board's first check aren't announced as new.
- **Tagging:** Gemini reads each new job's role, seniority, experience, location, work mode and skills, 15 jobs per
  call within a daily budget. A keyword tagger takes over when Gemini is unavailable.
- **Matching and alerts:**
  - users are matched on role, location, experience and skills;
  - good matches arrive instantly on Telegram, with the company's logo card, a direct apply link and feedback
    buttons;
  - the rest come in an evening digest at 20:00 IST.
- **Telegram bot:**
  - onboarding in five steps, with an optional resume PDF whose contact details are removed before Gemini sees it;
  - `/jobs`, `/prefs`, `/skills`, `/upload`, `/pause`, `/stats`, `/delete`.
- **Recent matches:** open India jobs from the last 30 days, including older jobs analysed nightly
  ([#14](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/14)).
- **Kafka event bus** on Aiven, with an outbox relay and a dead-letter topic; an in-process bus for local runs.
- **Scheduling:** QStash-signed `/internal/tick`, `/internal/digest` and `/internal/maintenance`, with locks, board
  backoff and retention.
- **Public website:** `/`, `/live`, `/stats`, `/privacy`, `/status` and a JSON API.
- **Delivery:** CI on every pull request (unit and Testcontainers integration tests, image build and start), and
  deploys to Render from `main`.

### Changed
- Boards with a live India or remote job in the last week are checked every 3 minutes, and quiet ones every 9 to 30
  minutes. This keeps the app inside Render's 5 GB/month outbound allowance
  ([#18](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/18)).

### Fixed
- The production image's entrypoint ([#1](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/1)).
- Ticks no longer exhaust the 5-connection database pool
  ([#5](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/5)).
- Render no longer restarts the app while the database pool is busy
  ([#8](https://github.com/yuvrajtiwary-bitmesraece/earlybird/issues/8)).

[Unreleased]: https://github.com/yuvrajtiwary-bitmesraece/earlybird/compare/v1.3.0...HEAD
[1.3.0]: https://github.com/yuvrajtiwary-bitmesraece/earlybird/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/yuvrajtiwary-bitmesraece/earlybird/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/yuvrajtiwary-bitmesraece/earlybird/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/yuvrajtiwary-bitmesraece/earlybird/releases/tag/v1.0.0
