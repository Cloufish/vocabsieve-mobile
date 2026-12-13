# A6 deferred items and rulings

Milestone A6 covers the remaining settings tabs, pronunciation, frequency lists, and the built-in fr/es/it/ru word forms. It was finished on 2026-12-13 at commit 4cf1a68 on `feat/settings`. All 695 unit tests pass, and the release APK is 10,922,441 bytes.

## Emulator check (2026-12-13)
The A6 release APK was installed over the A5 build, which upgraded the database from v4 to v5. These checks passed:
- **Upgrade:** the library and its finished state survived the upgrade.
- **Settings list:** the order is Profiles, General, Sources, Processing, Anki, Network, Interface, Misc, Player, Manage local resources.
- **Frequency list:** "Download for German" imported 50,000 words. After selecting it in General, the mining sheet showed ★★★★★ for "Hund".
- **Wiktionary audio:** with it enabled, the sheet offered De-Hund, De-Hund2 and De-at-Hund.
  - Tapping a chip played it; a decoder ran and no error was shown.
  - With the Pronunciation field unmapped, the hint "Map the Pronunciation field in Settings → Anki…" appeared.

Not checked on the device:
- Theme and accent rendering (covered by unit tests).
- Forvo, which needs a key.
- Reset and Delete all user data.
- The Lingva Test button. lingva.lunar.icu was unreachable from the emulator at the time, so Group 2 showed "unavailable".

## Rulings made during A6
1. **Forvo goes only through its official API, with the user's own key.** forvo.com answers scripted page requests with 403. Cost if wrong: Forvo needs a paid key.
2. **Wiktionary audio was added as a free pronunciation source,** using the MediaWiki API. Cost: one extra source.
3. **"Check for updates" was dropped,** because the app has no release channel. Cost: one setting missing.
4. **Per-dictionary lemma policy has a "Default" option,** which uses the Sources tab policy. Cost: none known.
5. **Frequency star thresholds** are 1 500, 5 000, 15 000, 30 000 and 60 000. Cost if wrong: stars are calibrated differently from the desktop.
6. **Frequency downloads come from hermitdave/FrequencyWords 2018, 50k lists (CC BY-SA 4.0).** Japanese has no list, and Chinese uses `zh_cn`. Cost: Japanese needs an imported list.
7. **What Reset settings keeps:** profiles, all library folders and the Forvo key. It clears the other settings and re-seeds new-profile defaults for every profile except a German profile "1". Room data is untouched.
8. **Delete all user data** calls `clearApplicationUserData()`, which closes the app.
9. **Which settings are per profile and which are shared:**
   - Per profile: frequency list, lemmatize-before-frequency, preprocessing rules, pronunciation sources and policy, Forvo format, image format, clip padding.
   - Shared: theme, accent, Material You, text scale, frequency display, per-dictionary processing, Forvo key.
10. **The pronunciation task amended `MIGRATION_4_5` instead of adding v6,** since v5 had not shipped. Cost if wrong: an emulator already at v5 needs a reinstall.
11. **At the user's request, fr/es/it/ru word forms are built into the app.** This supersedes A5 ruling 1. The APK limit was raised to 12 MB. Cost: the APK is about 5 MB larger.
12. **In dark mode the accent is lightened** (45% toward white) so controls reach 3:1 contrast, instead of using the raw accent colour. Cost: accents look paler in dark mode.
13. **Some minor findings were fixed in their task's fix round** because they were cheap and user-visible:
    - A catastrophic regex could freeze the screen.
    - A frequency download held the database lock.
    - Apostrophes were stripped from frequency words.
    - Forvo HTML error pages showed as raw text.
    - Preview playback errors were silent.
14. **A pronunciation preview takes audio focus,** so it pauses the audiobook, which then stays paused. Mining already auto-pauses, so this was accepted.

## Deferred (minor; the final review judged them safe to leave)
- **Interface:**
  - The theme can flash for one frame at launch.
  - The theme and text-scale wiring have no tests.
  - `tertiary` uses the same colour as `secondary`.
  - The contrast of the light-mode `onPrimary` text is not tested.
- **General:**
  - The custom web pattern state is keyed on the language, not the profile.
  - A custom pattern still being typed is lost on Back.
- **Misc:** the image quality slider uses 0 to mean "Default", which isn't obvious.
- **Processing:**
  - skipTop counts per dictionary entry; the label doesn't say so.
  - A freshly added empty rule shows red at once.
  - A tag whose attributes span two lines is treated as text by the Markdown line mapper.
  - The MARKDOWN mode newline path has no test.
- **Frequency lists:**
  - A deleted list's name stays selected in other profiles; it shows no rank, so it's harmless.
  - Re-importing a list under the same name with a different language silently replaces it.
  - The result message isn't cleared, and deleting a list shows no confirmation.
  - A header line in an imported file is ranked as a word.
  - Importing a 1M-word list briefly needs about 100 MB of memory.
  - Truncation at the 1M-word cap is silent.
  - The import's busy and message state is lost when the screen is re-entered while an import is still running.
- **Pronunciation:**
  - The Forvo key and format are cached at startup, so a sheet opened in the first milliseconds could miss a stored key.
  - The recording is downloaded even when Anki sending is disabled.
  - The stale-word test relies on an eager dispatcher.
  - A late preview error can show after the word has changed.
- **Sources screen (found on the emulator):** the pronunciation checkboxes only respond to the box, not to their label. Make the whole row toggleable.
