# Troubleshooting

[Guide](README.md) · Previous: [All settings](settings.md)

Tap the coloured dot at the top of any page first. [Anki status](anki.md#the-anki-status-page) shows most problems with Anki, and how to fix them.

## Books

**A book doesn't show up.**
Pull the library down to look again. Check that the `.mp3` files are directly in the book's folder, that the folder is inside a [library folder](settings.md#player) of the active profile, and that its name doesn't start with a dot. Other audio formats, such as `.m4b`, aren't supported.

**Chapters of one book show up as separate books.**
Each folder with `.mp3` files is a book. Put the files in one folder, or name the folders `CD1`, `CD2` and so on.

**A book says "No transcript".**
The `.srt` file needs exactly the same name as the `.mp3`: `01 - Kapitel 1.mp3` and `01 - Kapitel 1.srt`.

**"This book is protected (DRM) and can't be opened".**
The app can only open e-books without copy protection.

**"Folder access lost or unavailable".**
Tap **Re-add** and pick the folder again.

**The cover is wrong.**
Put your own `cover.jpg` in the book's folder.

## Playing

**The text runs ahead of the audio, or behind it.**
Correct it with ⋮ → [Transcript timing…](player.md#correct-the-transcripts-timing). If it drifts more and more during a chapter, the transcript was made from another recording and has to be made again.

**The text doesn't scroll along any more.**
Tap **Follow**. If it never follows by itself, check [Follow playback again after scrolling](settings.md#player).

**Playback stops when the screen is off.**
Some phones close apps to save battery. Open the Anki status page and tap **Battery optimisation: this app**, then allow the app to run without limits.

## Looking up words

**"No definition found".**
Try another dictionary with the arrows on [the full card](looking-up-words.md#the-full-card), or turn off **Look up the dictionary form**. If it happens often, [add a dictionary](dictionaries.md#download-a-free-dictionary).

**"No Group 1 dictionary installed yet".**
The dictionaries in your first group aren't on the phone. [Add one](dictionaries.md#choose-which-dictionaries-are-asked) in **Settings → Sources**, and remove those marked **(not installed)**.

**Lookups are slow.**
Online dictionaries need a moment. Put a [downloaded dictionary](dictionaries.md#download-a-free-dictionary) at the top of Group 1.

**The definition looks messy.**
Try another **Display mode** for that dictionary under [Processing](dictionaries.md#adjust-how-a-dictionary-is-shown).

**Google Translate doesn't answer.**
The app asks Google through an address that isn't meant for apps, and it may stop working at any time. Use a dictionary instead, or your own [Lingva server](settings.md#network).

## Cards

**No cards arrive in Anki.**
Look at the [Anki status page](anki.md#the-anki-status-page):

- **Red:** AnkiDroid isn't installed or hasn't given access. A button on the page fixes it. With AnkiConnect, check that Anki is running on the computer, that the address is right, and that [it accepts connections from the network](anki.md#connection).
- **Amber:** the deck, note type or a field is missing in Anki. The page names it.
- **Grey:** turn on **Enable sending notes to Anki** in **Settings → Anki**.
- **Queued or failed cards:** tap **Retry now**.

**"View in Anki" shows an empty list.**
AnkiDroid only searches the deck that was last chosen in its card browser. Go back once, tap the deck's name at the top of the browser, choose **All decks**, and try again.

**"Already in Anki — not added".**
You already have a card for this word. Delete the old one from the popup if you want a new one.

**The sentence audio cuts off a word.**
Move its start or end on [the full card](looking-up-words.md#the-full-card). If it happens often, raise **Clip padding** in [Settings → Player](settings.md#player).

**There is no recording of the word.**
Turn on Forvo or Wiktionary audio in [Sources](dictionaries.md#pronunciations), and check in **Settings → Anki** that **Word audio** goes into a field. Not every word has a recording.

## Colours

**No words are coloured.**
The colours appear after the app has read your cards once. Open the Anki status page and tap **Refresh now**. Also check that **Colour words in the transcript** is on in **Settings → Tracking**.

**A word I know is blue.**
It isn't in the cards the app looks at. Check the **Deck** in **Settings → Tracking**, and [Match fields](word-colours.md#match-fields) if you use your own note type.

**Too many words are amber.**
Words in the sentences of your cards count as well. Set the sentence to **Ignore** under [Match fields](word-colours.md#match-fields).

## Something else

[Open an issue](https://github.com/Cloufish/vocabsieve-mobile/issues) and say what you did, what happened, and which version of the app you use (**Settings → About**). Issues are public, so leave out personal details and never post your Forvo key or Hardcover token.
