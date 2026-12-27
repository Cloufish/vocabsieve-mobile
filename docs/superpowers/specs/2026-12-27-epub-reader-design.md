# EPUB reader — design

## Why
The user reads e-books in the languages they learn and wants the same mining workflow as in the audiobook player: tap a word, look it up, add a card. This reverses the 2026-12-14 decision to drop the e-book reader (A8). The new scope is EPUB only.

## Decided by the user (2026-12-27)
- **Where books come from:** `.epub` files in the profile's existing library folders. They show in the library next to the audiobooks, marked with a book icon. Same tabs (New / Started / Finished), favourites and search.
- **Layout:** one continuous scrolling column per chapter, like the transcript. The reading position is remembered per book.
- **Features carried over from the player:**
  - Tap a word to open the lookup sheet; long-press and drag to select several words. Add a card exactly as in the player. The sentence goes on the card. There is no audio clip; Sentence audio stays empty.
  - Known/learning word colours, from Anki and the tracking scores.
  - Bookmarks and Find in book.
- **Not carried over:** reading doesn't count as "seen". Heard lines no longer count either; that was removed from the player in 0.11.17.
- **Forvo warning:** shown in both places, only while no Forvo API key is set.
  - In the reader: a dismissible banner at the top saying cards will have no pronunciation audio, with a button that opens the setting.
  - In the lookup sheet opened from the reader: a one-line note.

## Approach
- **Parsing.** No new library. An EPUB is a zip.
  - Use `java.util.zip` and Android's `XmlPullParser` to read `META-INF/container.xml`, then the OPF (title, author, cover, spine order), then the TOC (nav.xhtml or toc.ncx) for chapter names.
  - Turn each spine XHTML into a list of paragraphs: block elements become paragraphs, and inline tags are flattened to text. Images, CSS and scripts are ignored.
  - DRM-protected books (`META-INF/encryption.xml` with content keys) are reported as "This book is protected (DRM) and can't be opened".
- **Model.** A `Book` gets a kind: audiobook or e-book. An e-book's chapters come from the spine and have no mp3. The library scan picks up `.epub` files: each file is one book, shown in its folder's collection if it has one.
- **Reader screen.**
  - A new route `reader/{bookId}` with a `ReaderViewModel`.
  - The paragraph list reuses the transcript's word rendering, tap handling and selection (`TranscriptView` building blocks), without timestamps.
  - Sentences are split from paragraphs for the card's Sentence field.
  - The chapter list sits in the title, as in the player.
- **State.**
  - Position is chapter index plus paragraph index, saved in the existing `BookState` table (position fields reused, with the paragraph stored in place of milliseconds).
  - Finished is set when the last chapter's end is reached, or by hand.
  - Bookmarks use the existing table, with paragraph indexes.
- **Mining.**
  - `MiningRequest` for an e-book has no cue times and no clip.
  - The mining sheet hides the clip controls when there is no audio. That path already exists for "Mine this moment" without a transcript.

## Non-goals
MOBI and PDF, page-turn layout, read-aloud/TTS, syncing an EPUB with its audiobook, reading counting as "seen", and editing or annotating books.

## Left to the builder
How paragraphs split into sentences (reuse the transcript's sentence rules); exact banner wording; the e-book icon.
