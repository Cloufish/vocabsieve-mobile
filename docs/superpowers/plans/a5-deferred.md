# Plan A5: deferred items and rulings

Collected from the A5 review ledger before its workspace was deleted.

## Deferred items
- **Library rescan:**
  - A scan that throws after a profile switch leaves the library on its spinner, because `loaded` stays false. Guard it with try/finally.
  - Adding or removing a folder in the same profile also blanks the list briefly while it rescans.
- **Startup:** no tests check that StatusMonitor, Outbox and Library actually wait for `ready`.
- **Profiles store:** if `profiles_json` is ever corrupted, the list collapses to [German] and other profiles' keys are left orphaned.
- **Lemmatizers and language packs:**
  - `LemmatizerRegistry` caches every lemmatizer forever. Keep only the active language plus German.
  - `forLanguage` is not suspend.
  - The `englishName` test is brittle across JDKs.
  - Hebrew `he` vs `iw` is unverified against Lingva and Wiktionary.
  - A process kill mid-download leaves a stale `.tmp` file. It is overwritten next time.
  - Download progress runs on the IO dispatcher.
  - Downloads have no cancellation or concurrency tests.
  - If `onChanged` throws, the pack state stays Downloading.
  - The `PACK_SIZE_MB` estimates are static.
- **Mining sheet:** `deps.profile()` throwing leaves the session's profile never completed. Same failure mode as the DataStore read before A5.
- **Japanese / Chinese:**
  - `isMultiWord` uses spaced tokenizing for CJK selections.
  - The deinflector is keyed on the "ja" code.
  - The transcript shows one spaced frame on entry to a CJK profile.
  - The per-tap dictionary query count is unmeasured on a real device with a large JMdict.
- **Playback after a switch:** the old book keeps playing in the service, but its player screen can't be reopened until the user switches back.
- **Code tidiness:**
  - AppNav.kt keeps growing; extract a ProfileActions helper.
  - `settings` now depends on `dict` for the built-in source names.

## Rulings made while the user was away
1. French, Spanish, Italian and Russian word-form data is downloaded on demand instead of bundled, which keeps the APK under 6.8 MB. Cost if wrong: a one-time download per language.
2. Per-book deck overrides and player settings stay shared across profiles. Book ids differ per profile anyway.
3. A profile switch landing exactly while a mining sheet opens can show mixed groups in that one sheet. Accepted; reopening fixes it.
4. The Task 5 fix went into the final fix wave instead of a separate round, to save tokens. The fix got one re-review.
5. The "Mine this moment" length and the headset mapping are shared, not per profile: they live on the Player settings screen.
6. French and Italian elision handling (l'homme → homme, j'ai → avoir, dell'anno → anno) was added in A5 although the plan didn't list it.
7. A note queued before A5 (no profile id) falls back to the German profile's deck.
8. A profile's web-lookup link follows a language change only while it is still the default link; a custom link is kept.
