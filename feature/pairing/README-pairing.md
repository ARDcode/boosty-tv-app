# Signing in

The TV has three routes:

- **Войти на этом ТВ** — native phone number and six-digit code fields. The main
  button requests the code, then confirms it. Focus opens the TV keyboard;
  D-pad Up/Down moves through the controls after dismissing the IME with Back.
- **С телефона или компьютера** — browser pairing at `http://<TV-IP>:8765/link`.
  Instructions adapt to Android, iPhone/iPad or a computer. A desktop can save
  the ready-made bookmark by dragging it onto its bookmarks bar.
- **Вставить токен** — manual session import.

## Native phone login

`PhoneLoginViewModel` holds phone, code and server verification ID only in memory.
It generates one device UUID for both requests. `BoostyPhoneLogin` uses the same
form-encoded requests as Boosty's public web client (checked 2026-10-19):

- `POST /auth/phone/verification_code/send`: phone, device_id, device_os=web.
- `PUT /auth/phone/verification_code/confirm`: the same values, the opaque code
  from the first response, and the six-digit sms_code entered by the user.

The service uses the unauthenticated API client and never submits bearer tokens
from another session. CAPTCHA requirements and rate limits are surfaced as safe
messages; challenges are not bypassed. A confirmed access/refresh pair is saved
before opening the feed.

## Browser pairing

The local java.net server starts when the QR screen opens and stops after one
successful import or when that screen is left. There is no time limit. Reopening
uses the same short link and a fresh internal key.

The saved bookmark runs on exact HTTPS Boosty, validates the local callback,
reads the session and seals it with AES-GCM. It returns ciphertext in a fragment
to `/link`; the page removes the fragment and asks the user to confirm before
POSTing ciphertext to `/pair`. Legacy keyed `/p/<key>` callbacks and manual form
submissions remain supported.

The 32-byte key is available to the local page. This is a trusted-LAN flow; HTTP
itself does not authenticate the TV. No external relay or third-party token
storage is involved.

## The app on an Android phone

The same APK opens `CompanionActivity` on a phone. `CompanionSignInViewModel`
looks for TVs with an open QR screen (`HomeNetworkTvs`: the phone's own /24,
port 8765, recognised by the `/link` page, so any TV version and Apple TV work),
then opens Google or Twitch in a browser tab. Boosty's redirect page passes the unspent
code to `127.0.0.1:<port>` (`BrowserReturnServer`); the attempt's own `state`
must come back with it. The phone posts the code to `/p/<key>/code`, exactly as
the page does, and the TV exchanges it.

Twitch works the same way in the browser, but the phone exchanges the code
itself, and a phone number is confirmed on the phone with the TV's own
`PhoneLoginFlow`. Both end with a session that goes to `/pair` in the bookmark's
AES-GCM envelope: earlier TV versions take every code for a Google one, but all
of them accept that envelope. A session the TV did not take stays in memory for
another try, so a sleeping TV does not cost a second SMS.

- `boostytv://tv?host=…&port=…` comes from the page's button and may come from
  any other page, so only home-network addresses are accepted.
- `SignInWaitService` keeps Android from freezing the app behind the browser.
- Sockets are bound to the home network, which gets around a phone VPN that
  allows it.
- `redirectToLocalhost` is Boosty's own developer option (checked 2026-12-28).
  Without it the QR page still works.

## Checks

- `HomeNetworkTvsTest`, `BrowserReturnServerTest`, `CompanionSignInViewModelTest`:
  search, address limits, the returned code, refusals, cancelling.
- `SessionHandOverTest`: the sealed session with Android's own ciphers; opt-in
  against a TV running elsewhere.
- `CompanionEntryTest`: a TV opens the TV app, a phone opens the helper.
- `LanAddressVpnTest`: the address to show and the way around a VPN.

- `PhoneLoginViewModelTest`: requests, confirmation, cooldown and state resets.
- `PhoneAndRefreshProtocolTest`: HTTP methods, fields, token rotation and 401 replay.
- `PhoneLoginRemoteTest`: native fields, TV IME and remote activation.
- `ChromeBookmarkTest`: opt-in saved-bookmark test in Android Chrome.
- `LiveRefreshTest`: opt-in real refresh and authenticated request after TV login.
