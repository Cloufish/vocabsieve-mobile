# Looking up words and making cards

[Guide](README.md) · Previous: [The e-book reader](reader.md) · Next: [Dictionaries and pronunciations](dictionaries.md)

Tap a word in a transcript or an e-book, and a popup shows what it means. This is where cards are made.

<img src="images/popup.png" width="260" alt="The popup: the word Ungeziefer, its definitions, its sentence with the word marked, and the buttons Edit and Add note">

## The popup

From top to bottom:

- **The word**, in its dictionary form. Tap *dachte* and you see *denken*.
- **The definition** and the dictionary it came from. With [two groups](dictionaries.md#two-groups-two-definitions), a second one follows.
- **The sentence**, with your word marked. For German and Dutch verbs that split up, both parts are marked: *fängt … an* belongs to *anfangen*.
- **A notice**, when there is something to know, such as **Already in Anki — not added**.

**Add note** makes the card. **Edit** opens the full card first. Tap outside the popup to close it without making one.

Playback pauses while the popup is open. When you close it or add the card, playback goes on from the start of the line. All of this [can be changed](settings.md#player).

### Phrases

Press and hold a word, then drag to select several. The card is then about the whole phrase. In the transcript, a phrase has to be within one line.

## The full card

Tap **Edit** in the popup to check and change everything before the card is made.

<p>
  <img src="images/card-top.png" width="260" alt="The full card: sentence, word, a switch for the dictionary form, and two definitions">
  <img src="images/card-bottom.png" width="260" alt="The rest of the card: audio with start and end, pronunciations, tags and deck">
</p>

| Part | What you can do |
|---|---|
| **Sentence** | Correct a mistake in the transcript, or shorten the sentence |
| **Word** | Type another word to look that up instead. The arrow icon opens the word in your browser, on the site set under [Web lookup](settings.md#general) |
| **Look up the dictionary form** | Turn it off to look up the word exactly as it is written |
| **Definition 1**, **Definition 2** | Switch between your dictionaries with the arrows. The one you see goes on the card. **Edit definition** lets you change or shorten it |
| **Audio** | Play the clip, and move its start and end by half a second if a word is cut off |
| **Pronunciation** | Tap a recording to hear it and put it on the card. Tap **None** for no recording |
| **Tags** | Add tags for this card, separated by spaces |
| **Deck** | Tap to give this book [a deck of its own](anki.md#a-deck-for-each-book) |
| **View last note** | Opens the card you made last in AnkiDroid |

**Add note** makes the card, and **Discard** closes without making one.

Each card also gets a tag with the book's title, so you can find all cards from one book in Anki.

## Messages you may see

| Message | What it means |
|---|---|
| **Added "Haus"** | The card is in Anki. **View in Anki** opens it |
| **Queued "Haus" — Anki unreachable** | The card is safe in the app and [goes to Anki later](anki.md#cards-waiting-to-be-sent) |
| **Saved "Haus" — Anki is turned off** | Sending to Anki is turned off, so the card stays in the app |
| **Already in Anki — not added** | You have a card for this word. **Delete from Anki** removes the old one, with its review history, so you can make a new one |
| **Not added: no definition found …** | No dictionary knows the word. Try another one with the arrows, or type a definition in **Edit** |
| **No Group 1 dictionary installed yet …** | None of the dictionaries in your first group is installed, so the English Wiktionary is used. See [Sources](dictionaries.md#choose-which-dictionaries-are-asked) |
| **Goes to the deck "…", which isn't named after this book** | A reminder, in case you use a deck for each book. Tap it to choose one |
| **May be part of a sentence** | The subtitle doesn't end like a sentence. Check whether something is missing |
| **Check the sentence — no transcript for this moment** | The card was made from the audio alone. Type what you heard |
