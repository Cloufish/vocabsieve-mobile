# Plan A2: deferred minors, carried notes and rulings

This was collected from the A2 review ledger when its workspace was deleted.

## Carried to A3
- The outbox must retry on app start and on returning to the foreground, not only on `StatusMonitor.connected`. `connected` doesn't re-emit on resume if the status was CONNECTED before `stop()`.
- `AnkiPrefs.enabled = false` still polls and shows a red dot. Show a grey "Disabled" dot instead, and stop polling.
- A config recheck triggered by a URL change can still hit the old URL, because of the order in which the `apiUrlNow` cache updates. Pass the URL explicitly or read prefs.
- Add the client tests that A3 will need when it uses these paths: non-2xx response with a body, the 80-character truncation, `canAddNotes`, and `findNotes`.

## Carried to A4
- Rotating the screen within the 500 ms debounce can revert an edit on the Anki settings screen. Use `rememberSaveable` for the text state.

## Carried to A5
- `notesInfo` returns `{}` for deleted note ids, which fails the whole batch. Skip empty objects.

## Deferred minors
- HTTP: a blocking `HttpURLConnection` can't be cancelled promptly. It is bounded by the 3 s connect timeout and the 5–60 s read timeout, and can hold `checkLock` after `stop()`.
- StatusMonitor: `start`/`stop` are main-thread-only, and this isn't documented. No test is left for the poll-loop `catch`/`recordUnexpected` path. The test's `dsScope` job is never cancelled.
- Status page:
  - The Transcripts and Fix-it cards are indented inconsistently.
  - The `configError` branch is awkward.
  - The status is collected twice in AppNav.
  - The amber rule, `relativeAge` and "All good" are untested.
- Anki settings:
  - A deck-creation failure after the model is created leaves an orphan model. It can be retried now, because AlreadyExists creates the deck.
  - The `<disabled>` test is weak.
  - The URL field isn't refreshed after normalisation.
  - `did` is null in `addNewCustomModel`.
- Cosmetic: import order; `AnkiSettingsTest` doesn't need Robolectric; an unused import in AnkiConnect.

## Rulings made while the user was away
- Background polling is off. The spec allows "every 60 s or not at all". Cost if wrong: queued notes wait until the next time the app is opened.
- `usesCleartextTraffic=true` applies globally, because the API URL is editable and may be a LAN IP. Cost: none for a personal, sideloaded app.
- The Anki settings tab was built in A2 instead of A4, so the config check is usable now.
- A config-check error (`configError`) shows on the config card and turns the status dot amber.
- The explicit config recheck is kept after "Use default note type". The note type can be newly created in Anki while prefs don't change.
- The AnkiDroid API comes from JitPack (`com.github.ankidroid:Anki-Android:api-v1.1.0`, limited to that group), because Maven Central's `com.ichi2.anki:api` returned 404. This needed `tools:replace` on `allowBackup` and `label`, and turning off one AnkiDroid-internal lint rule.
