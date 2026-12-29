# Privacy policy for VocabSieve Mobile

Effective 29 December 2026

VocabSieve Mobile is an audiobook player and e-book reader for language learners, published by Cloufish. This policy says what the app stores, what it sends and to whom.

**In short:** there is no account, no advertising, no analytics and no crash reporting. Cloufish runs no server for the app and receives nothing from it. What you do in the app stays on your phone, except for the online features described below, which talk directly to the service named.

## What the app stores on your phone

- the library folders you pick, your place in each book, bookmarks, favourites and finished books
- your listening time per day, the words you have heard or looked up, and how well you know each word according to Anki
- the cards you make, with their sentence and audio clip
- dictionaries and word lists you import or download
- your settings, including a Forvo API key or Hardcover token if you enter one

The app reads the audiobooks, transcripts and e-books in the folders you pick. It never uploads the files.

## What the app sends, and to whom

Every service below also receives what any internet connection reveals: your IP address, the time and the app's name and version. What each service does with it is covered by its own privacy policy.

| Feature | What is sent | To whom | When |
|---|---|---|---|
| Definitions | the word you look up and its possible dictionary forms | [Wiktionary](https://foundation.wikimedia.org/wiki/Policy:Privacy_policy) (Wikimedia Foundation) | when you tap a word and Wiktionary is one of your sources, or none of your dictionaries is installed |
| Translations | the word, its language and yours | [Google Translate](https://policies.google.com/privacy), or the Lingva server you enter | only if you add Google Translate as a source. The version on Google Play only uses a Lingva server |
| Pronunciations | the word and its language, and for Forvo your API key | Wiktionary, Forvo | only if you turn them on |
| Missing covers | the title of a book without a cover, with its series or author | [Apple](https://www.apple.com/legal/privacy/) (iTunes search) and [Open Library](https://archive.org/about/terms) (Internet Archive) | when the library shows such a book. Turn it off with "Download missing covers" in Settings → Player |
| Downloads | which file you download | [Hugging Face](https://huggingface.co/privacy) and [FreeDict](https://freedict.org/) for dictionaries, [GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement) for cognate lists | only when you look for or download one |
| Hardcover | your token, the titles and authors of your books, which shelf they are on, when you started and finished them, your progress, and the ratings and reviews you write | [Hardcover](https://hardcover.app) | only if you enter a token |
| Goal webhook | the date, your profile's name and language, minutes listened, your goal, cards added and your streak | the address you enter | only if you enter one, once a day when you reach your goal |
| Web lookup | the word | the website set in Settings → General, in your browser | when you tap "Web lookup" |

The addresses built into the app use encrypted connections (HTTPS). An address you enter yourself, such as a computer on your home network, may use an unencrypted one.

## Anki

The app adds your cards to AnkiDroid on your phone, or to Anki through the AnkiConnect address you enter. To colour words, it also reads which words are in your cards and how well you know them. That happens between the app and your own Anki. If you sync Anki with AnkiWeb, AnkiWeb's privacy policy applies to that.

## Permissions

- **Internet:** the features above.
- **Notifications and playing in the background:** the player controls and the optional evening reminder.
- **Start after a restart:** to set that reminder again.
- **AnkiDroid's database:** to add cards and read which words you know. Android asks you first.

The app doesn't use your location, contacts, camera or microphone, or an advertising ID.

## How your data is protected and how long it is kept

Everything is kept in the app's private storage, which other apps can't read, and is left out of Android's cloud backup. It stays there until you delete it:

- **Settings → Misc → Delete all user data** erases everything the app has stored. So does uninstalling the app.
- Cards already in Anki, and shelves, progress and ratings already on Hardcover, stay there until you delete them there.

Cloufish holds no data about you, so there is nothing to request or delete there.

## Changes and questions

Changes to this policy appear on this page, and its [history](https://github.com/Cloufish/vocabsieve-mobile/commits/main/PRIVACY.md) shows every earlier version.

Questions about privacy? [Open an issue on GitHub](https://github.com/Cloufish/vocabsieve-mobile/issues). Issues are public, so please leave out personal details.
