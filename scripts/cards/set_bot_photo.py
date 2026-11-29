"""Sets the bot's profile photo with the Bot API's setMyProfilePhoto (Bot API 9.4 and later; issue #41).

Usage: python -I scripts/cards/set_bot_photo.py <env file> docs/brand/avatar.jpg

Reads only the TELEGRAM_BOT_TOKEN line of the env file, so it works with .env (dev bot) or a prod env file without
loading anything else. Prints OK, or Telegram's error message; never the token. Telegram wants a JPEG for a static
profile photo, and keeps the earlier photos in the bot's photo history, so run it only when the photo changes.
"""
import json
import sys
import urllib.error
import urllib.request
import uuid

env_file, photo_file = sys.argv[1], sys.argv[2]
token = None
for line in open(env_file, encoding="utf-8"):
    if line.startswith("TELEGRAM_BOT_TOKEN="):
        token = line.rstrip("\r\n").split("=", 1)[1].strip().strip('"')
if not token:
    sys.exit(f"FAIL: no TELEGRAM_BOT_TOKEN in {env_file}")
photo = open(photo_file, "rb").read()
if photo[:2] != b"\xff\xd8":
    sys.exit(f"FAIL: {photo_file} is not a JPEG")

# multipart/form-data: the InputProfilePhotoStatic as JSON, and the file it points at with attach://.
boundary = uuid.uuid4().hex
body = b"".join([
    f"--{boundary}\r\n".encode(),
    b'Content-Disposition: form-data; name="photo"\r\n\r\n',
    json.dumps({"type": "static", "photo": "attach://avatar"}).encode(), b"\r\n",
    f"--{boundary}\r\n".encode(),
    b'Content-Disposition: form-data; name="avatar"; filename="avatar.jpg"\r\n',
    b"Content-Type: image/jpeg\r\n\r\n",
    photo, b"\r\n",
    f"--{boundary}--\r\n".encode(),
])
request = urllib.request.Request(f"https://api.telegram.org/bot{token}/setMyProfilePhoto", data=body,
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
try:
    with urllib.request.urlopen(request, timeout=60) as response:
        print("OK" if json.loads(response.read()).get("ok") else "FAIL")
except urllib.error.HTTPError as e:
    try:
        print("FAIL:", json.loads(e.read()).get("description", e.code))
    except ValueError:
        print("FAIL: HTTP", e.code)
except OSError as e:  # network errors; the message never holds the URL, but keep to the type to be safe
    print("FAIL:", type(e).__name__)
