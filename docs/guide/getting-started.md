# Getting started

[Guide](README.md) · Next: [The library](library.md)

## What you need

- A phone or tablet with Android 10 or later.
- [AnkiDroid](https://play.google.com/store/apps/details?id=com.ichi2.anki), if you want flashcards. The app also works without it.
- Your own books: `.mp3` audiobooks, ideally with `.srt` transcripts, or `.epub` e-books without copy protection (DRM).

## Install the app

1. Download the `.apk` file from the [latest release](https://github.com/Cloufish/vocabsieve-mobile/releases/latest).
2. Open it on your phone. Android asks you to allow installing apps from your browser or file manager.
3. Open VocabSieve Mobile. If AnkiDroid is installed, tap **Continue** and then **Allow**, so the app can add cards. If you tap **Not now**, your cards wait in the app until you allow it.

To update, install a newer `.apk` over the old one. Your settings and places in your books stay.

## Arrange your books

Put your books in one folder on the phone, for example `Audiobooks`. The app works out what is a book from the folders:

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

- **A folder with `.mp3` files directly in it is a book.** Each file is a chapter, in natural order, so `2` comes before `10`.
- **A transcript** is an `.srt` file with the same name as its `.mp3`.
- **Each `.epub` file is a book** of its own.
- **A folder that holds two or more books is a collection**, such as a series.
- **Folders named `CD1`, `CD 2`, `Disc 03` or `Disk-4`** are parts of one book, as long as the folder around them holds nothing but discs.
- **Hidden folders**, whose names start with a dot, are skipped.

### Where transcripts come from

The app doesn't make transcripts. Any speech-to-text tool that writes `.srt` files will do, such as [Whisper](https://github.com/openai/whisper). Aim for one sentence per subtitle: the subtitle becomes the sentence on your card, and its start and end decide which piece of audio goes with it.

A book without transcripts still plays, and you can still make cards from it with [Mine this moment](player.md#books-without-a-transcript).

## Set up your language

The app starts with a profile called **German**. A profile holds everything that belongs to one language: its books, deck, dictionaries and listening goal.

- **Learning German?** Keep it.
- **Learning another language?** Tap the profile's name at the top left, choose **+ New profile…**, and pick the language. You can delete the German profile afterwards in **Settings → Profiles**.

More in [Profiles and languages](profiles-and-languages.md).

## Add your books

<img src="images/first-start.png" width="260" alt="An empty library with the button Add library folder">

Tap **Add library folder**, open the folder that holds your books and tap **Use this folder**. Android doesn't let apps use the top level of the storage or the Download folder itself, so keep your books in a folder of their own. The app only reads the folders you pick, and never changes or uploads your files.

When you add books to the folder later, pull the library down or tap ↻ to find them.

## Connect Anki

Open **Settings → Anki**:

1. Leave **Connection** on **AnkiDroid**.
2. Tap **Use default note type**. This creates a note type in AnkiDroid with all the fields the app fills in.
3. Choose your **Deck**. Tap the box and type part of a deck's name to find it. On the German profile the box starts with an example; replace it with your own deck.

The coloured dot at the top of the screen turns green when everything is ready. Tap it to see what is wrong when it doesn't. More in [Anki](anki.md).

## Choose your dictionaries

Out of the box, definitions come from the English Wiktionary, which needs an internet connection. To look words up offline, download a free dictionary:

1. Open **Settings → Manage local resources** and tap **Find dictionaries for** your language.
2. Tap **Download** next to one of them, then **Import**.
3. Open **Settings → Sources** and tap **Add to Group 1** under the new dictionary. Move it to the top with ↑, so it is asked first.

On the German profile, Group 1 also lists four dictionaries marked **(not installed)**. They are examples. Remove them with ⋮ → **Remove**, or leave them; the app skips them.

More in [Dictionaries and pronunciations](dictionaries.md).

## Make your first card

1. Open a book and play it.
2. Tap a word you don't know. Playback pauses and a popup shows its definition.
3. Tap **Add note**.

That's all: Anki now has a card with the word, its definition, the whole sentence and the sentence's audio. Playback goes on from the start of that line.

<p>
  <img src="images/popup.png" width="260" alt="The popup over the transcript: the word, its definition, its sentence and the Add note button">
  <img src="images/anki-card.png" width="260" alt="The finished card in AnkiDroid: the sentence, the word and its definition">
</p>
