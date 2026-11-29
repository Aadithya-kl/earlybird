# Security policy

## Supported versions

Production always runs the latest commit on `main`, so only the
[latest release](https://github.com/yuvrajtiwary-bitmesraece/earlybird/releases/latest) gets fixes. If you run your
own copy, update to it.

## Reporting a vulnerability

**Please don't open a public issue.** Report it privately through
[GitHub's private vulnerability reporting](https://github.com/yuvrajtiwary-bitmesraece/earlybird/security/advisories/new).
Only the maintainer can see the report.

Please include:

- what an attacker could do, and what they'd need first;
- steps or a request that shows it, against your own copy rather than the production bot;
- the version or commit (`/actuator/info` shows both).

EarlyBird is maintained by one person in their spare time. Expect an acknowledgement within 7 days. Once a fix ships,
the report is credited in the release notes, unless you'd rather not be named.

## What's in scope

- **The Telegram webhook.** `POST /telegram/webhook` must reject requests without the secret header.
- **The scheduled job endpoints.** `/internal/*` must reject calls that QStash didn't sign.
- **Admin commands,** which must answer only the admin chat.
- **Users' data.** It's described on [/privacy](https://earlybird-22ht.onrender.com/privacy):
  - resume contents must not be stored;
  - contact details must be stripped before Gemini sees the text;
  - logs must contain no personal data;
  - `/delete` must erase everything.
- **Secrets** leaking through the repository, the Docker image, logs or error messages.
- **The public website and JSON API:** injection, missing escaping, or a weak Content Security Policy.

## Out of scope

- Denial of service against the free-tier hosting, or rate limits of third-party services.
- Vulnerabilities in Telegram, Render, Supabase, Aiven, Upstash or Google's services themselves. Report those to
  them.
- Social engineering, and findings that need a compromised device or account.
