<p align="center">
  <img src="docs/logo.svg" width="180" alt="VocabSieve Mobile logo: Hola, Ciao, Привет and Bonjour falling towards a sieve that has caught Hallo">
</p>

<h1 align="center">VocabSieve Mobile</h1>

<p align="center">
  An Android audiobook player and e-book reader for language learners.<br>
  Tap a word you don't know, see what it means, and send the whole sentence to Anki with its audio.
</p>

<p align="center">
  Inspired by <a href="https://github.com/FreeLanguageTools/vocabsieve">VocabSieve</a>, the desktop sentence mining tool by FreeLanguageTools.
</p>

<p align="center">
  <a href="docs/guide/getting-started.md"><b>Getting started</b></a> ·
  <a href="docs/guide/README.md"><b>Guide</b></a> ·
  <a href="docs/guide/settings.md"><b>All settings</b></a> ·
  <a href="docs/guide/troubleshooting.md"><b>Troubleshooting</b></a>
</p>

<p align="center">
  <a href="https://github.com/Cloufish/vocabsieve-mobile/releases/latest"><img src="https://img.shields.io/github/v/release/Cloufish/vocabsieve-mobile?label=download&color=1F4E5F" alt="Latest release"></a>
  <a href="https://github.com/Cloufish/vocabsieve-mobile/actions/workflows/ci.yml"><img src="https://github.com/Cloufish/vocabsieve-mobile/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-1F4E5F" alt="Android 10 or later">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0-1F4E5F" alt="Licence: GPL 3.0"></a>
</p>

| Follow the transcript | Look up a word | Read an e-book | Go on where you stopped |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/transcript.png" width="200" alt="The player: Kafka's Die Verwandlung with its transcript, the current sentence under a yellow marker and unknown words in blue"> | <img src="docs/screenshots/lookup.png" width="200" alt="A card on top of the transcript: the word Ungeziefer, its definition, its sentence with the word marked in yellow, and an Add note button"> | <img src="docs/screenshots/reader.png" width="200" alt="The e-book reader showing Kafka's Der Prozess with coloured words"> | <img src="docs/screenshots/library.png" width="200" alt="The library: at the top Die Verwandlung with the sentence it was left at, marked in yellow, and a Play button; below it three more books with their progress"> |

## How it works

1. **Listen or read.** The transcript scrolls along with the audio. Every word in it can be tapped.
2. **Tap a word.** Playback pauses and a popup shows its definition. The app finds the dictionary form for you: *dachte* looks up *denken*.
3. **Tap Add note.** Anki gets a card with the word, its definition, the full sentence and that sentence's audio, cut from your audiobook.
4. **Come back later.** The library opens with your book and the sentence you stopped at. One tap plays on from there.

Words are coloured by what is already in your Anki collection, so you can see what is worth learning:

| Colour | Meaning |
|---|---|
| Blue | Not in Anki yet |
| Amber | In Anki, still new or being learned |
| Plain | You know it: the card is mature |

## Get started

You need Android 10 or later, [AnkiDroid](https://play.google.com/store/apps/details?id=com.ichi2.anki), and your own books: `.mp3` audiobooks with `.srt` transcripts, or `.epub` e-books without DRM.

1. Download the APK from the [latest release](https://github.com/Cloufish/vocabsieve-mobile/releases/latest) and open it on your phone. Android asks you to allow installing apps from your browser. The app isn't on Google Play.
2. Tap the profile name at the top left to add a profile for the language you are learning.
3. Tap **Add library folder** and pick the folder that holds your books.
4. In **Settings → Anki**, allow access to AnkiDroid and choose a deck. **Use default note type** creates a note type with all the fields the app fills in.

Definitions come from Wiktionary at first, which needs an internet connection. For translations too, add Google Translate in **Settings → Sources**. For offline lookups, download a free dictionary or import your own in **Settings → Manage local resources**.

The [guide](docs/guide/README.md) explains each step with pictures, and describes [every setting](docs/guide/settings.md).

### Arrange your books

Each folder is a book, and each `.mp3` in it is a chapter. A transcript has the same name as its chapter. Books you group in a subfolder become a collection.

```text
Audiobooks/                         the library folder you pick
├── Die Verwandlung/                a book
│   ├── cover.jpg                   optional
│   ├── 01 - Kapitel 1.mp3
│   ├── 01 - Kapitel 1.srt          the transcript of chapter 1
│   ├── 02 - Kapitel 2.mp3
│   └── 02 - Kapitel 2.srt
├── Grimms Märchen/                 a collection
│   ├── Hänsel und Gretel/
│   └── Rapunzel/
└── Der Prozess/
    └── Der Prozess.epub            an e-book
```

The app doesn't make transcripts. Any speech-to-text tool that writes `.srt` files will do, such as [Whisper](https://github.com/openai/whisper). Aim for one sentence per subtitle, because the subtitle becomes the sentence on your card.

## Features

**Player**
- Repeat a line, jump from line to line, or pause after each one to practise speaking
- Playback speed, bookmarks, optional silence skipping
- Search the transcript, and correct its timing for each book
- Bookmark a sentence with a headset button, and make the card later

**E-book reader**
- One continuous scroll through the whole book, with search
- The same lookups, word colours and cards as in the player, with a Forvo recording of the word in place of the sentence audio

**Dictionaries**
- Import StarDict, MDict (`.mdx`), Lingvo DSL, Yomitan, JSON and CSV files
- Download free dictionaries from Wiktionary and FreeDict inside the app
- Two dictionary groups, so a card can hold, say, a definition and a translation
- Pronunciations from Wiktionary or Forvo (Forvo needs your own API key)

**Anki**
- Talks to AnkiDroid directly, or to AnkiConnect on a phone or computer
- A separate deck for each book if you want one, and your own note type and field mapping
- Warns about duplicates, and keeps cards in a queue while Anki can't be reached

**Progress**
- Daily listening goal, streak and an evening reminder, with the last seven days at the top of the library
- Optional [Hardcover](https://hardcover.app) sync: shelves, reading progress, ratings and reviews
- A separate profile, with its own books and settings, for each language

## Languages

| Language | What the app knows about it |
|---|---|
| German | Dictionary forms, separable verbs (*fängt … an* → *anfangen*), cognates |
| French, Spanish, Italian, Russian | Dictionary forms, elisions (*l'arbre* → *arbre*), cognates |
| English, Portuguese, Greek, Polish | Dictionary forms; English and Portuguese endings (*don't* → *do*, *fazê-lo* → *fazer*) |
| Dutch | Dictionary forms, separable verbs (*belt … op* → *opbellen*) |
| Korean | Dictionary forms, with particles and endings taken off (*학교에서* → *학교*) |
| Arabic | Dictionary forms, with the article, prefixes, suffixes and vowel marks taken off (*والكتاب* → *كتاب*); lines run from right to left |
| Chinese (Mandarin) | Finds the words in text without spaces; simplified and traditional spellings count as one word. Download the free Chinese dictionary too: Wiktionary online leaves out words of one character |
| Japanese | Finds the words in text without spaces, and the dictionary form of verbs and adjectives |
| Vietnamese | Finds words of several syllables (*sinh viên*) |
| Around 90 others | Lookups of the word as written |

The default Anki note type follows the profile's language: Chinese, Japanese, Korean and languages written from right to left get one of their own, with fitting fonts, sizes and direction.

## Privacy

There is no account, no advertising and no tracking. Your books stay on your phone. The [privacy policy](PRIVACY.md) says exactly what is sent where. The app goes online only for features that need it:

- online definitions and pronunciations: Wiktionary, and Google Translate, your own Lingva server or Forvo if you turn them on
- missing covers (Open Library and Apple's iTunes search)
- dictionaries and cognate lists you choose to download
- Hardcover and the listening-goal webhook, if you set them up

## Build it yourself

You need JDK 21 and the Android SDK.

```bash
git clone https://github.com/Cloufish/vocabsieve-mobile.git
cd vocabsieve-mobile/android
./gradlew testDebugUnitTest   # run the tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

The app is written in Kotlin with Jetpack Compose, Media3 and Room. The code is in [`android/app/src/main/java/app/vsmobile`](android/app/src/main/java/app/vsmobile), and design notes are in [`docs/superpowers`](docs/superpowers). The logo is generated by [`BuildLogo.java`](android/tools/BuildLogo.java).

Found a bug or missing something? [Open an issue](https://github.com/Cloufish/vocabsieve-mobile/issues).

## Licence

VocabSieve Mobile is free software under the [GNU General Public License, version 3](LICENSE). You may use, share and change it under that licence, and it comes with no warranty. The source of every released version is here, under the [tag](https://github.com/Cloufish/vocabsieve-mobile/tags) with its version number.

The lists in [`data/cognates`](data/cognates) are not part of the app and have their own licence, for non-commercial use only.

## Credits

VocabSieve Mobile is inspired by [VocabSieve](https://github.com/FreeLanguageTools/vocabsieve), the desktop sentence mining tool by FreeLanguageTools. VocabSieve is also under the GPL, version 3. VocabSieve Mobile is a separate project and isn't affiliated with it.

The app ships with data and fonts under their own licences:

- Dictionary forms for German, French, Spanish, Italian and Russian: [lemmatization-lists](https://github.com/michmech/lemmatization-lists) by Michal Měchura, ODbL 1.0
- Word lists for the other ten languages: made from [Wiktionary](https://en.wiktionary.org), through [Kaikki](https://kaikki.org) and [wiktionary-to-yomitan](https://github.com/yomidevs/wiktionary-to-yomitan), CC BY-SA 4.0
- Fonts: [Literata](android/third_party/fonts/Literata-OFL.txt) and [Atkinson Hyperlegible Next](android/third_party/fonts/AtkinsonHyperlegibleNext-OFL.txt), SIL OFL 1.1

The cognate lists you can download in the app come from [CogNet](https://github.com/kbatsuren/CogNet) by Khuyagbaatar Batsuren, Gábor Bella and Fausto Giunchiglia, CC BY-NC-SA 4.0.

The [full notices](android/app/src/main/assets/LICENSES-data.txt) are in the repository and in the app, under **Settings → About**. The books in the screenshots are in the public domain.
