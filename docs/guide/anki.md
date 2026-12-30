# Anki

[Guide](README.md) · Previous: [Dictionaries and pronunciations](dictionaries.md) · Next: [Word colours](word-colours.md)

The app adds cards to [AnkiDroid](https://play.google.com/store/apps/details?id=com.ichi2.anki) on your phone, or to Anki on a computer. Everything is in **Settings → Anki**.

<p>
  <img src="images/anki-settings.png" width="260" alt="Anki settings: the switch, the connection, deck, tags and note type">
  <img src="images/anki-fields.png" width="260" alt="The field mapping: which part of the card goes into which field">
</p>

## Connection

| Choice | When to use it |
|---|---|
| **AnkiDroid** | Your cards are on this phone. The app talks to AnkiDroid directly. Android asks once for permission |
| **AnkiConnect** | You want cards to go to Anki on a computer in your network, with the [AnkiConnect](https://ankiweb.net/shared/info/2055492159) add-on. Enter its address under **AnkiConnect API**, such as `http://192.168.0.5:8765` |

To use Anki on a computer, set `webBindAddress` to `0.0.0.0` in the add-on's configuration, or it only answers programs on the computer itself. Anki has to be running, and phone and computer have to be on the same network.

**Enable sending notes to Anki** turns the whole connection on or off. While it is off, new cards are only kept in the app. They are not sent later, even if you turn it on again.

## Deck and tags

Tap **Deck** and type any part of a deck's name to find it. `german books` finds `Languages::German::Books`. Without a deck, cards can't go to Anki, and a red line tells you so.

**Default tags** are added to every card, separated by spaces. The app adds the book's title as another tag.

### A deck for each book

To keep a book's cards apart, open the book and choose ⋮ → **Deck for this book…**.

<img src="images/book-deck.png" width="260" alt="The window Deck for this book, with a deck name and the buttons Use global deck and Use for this book">

The app suggests your usual deck with its last part replaced by the book's title. Change the name, or pick a deck with **Choose from Anki**. The deck has to exist in Anki: until it does, the book's cards go to your usual deck. **Use global deck** goes back to that deck.

## Note type

**Use default note type** is the easy way. It creates the note type `vocabsieve-notes` in AnkiDroid, creates your deck if it is missing, and maps all the fields. The front of the card shows the sentence, and the back adds the word, the definitions and the audio.

The button always works in AnkiDroid on the phone. If you send cards to a computer, sync AnkiDroid and the computer with AnkiWeb once, so both have the note type.

Some languages get a note type of their own, with fitting fonts, sizes and direction: `vocabsieve-notes-ja`, `-zh` and `-ko` for Japanese, Chinese and Korean, and one for each language written from right to left, such as `-ar` for Arabic.

You can also choose any note type you already have under **Note type**, and map its fields yourself.

## Fields

**Field mapping** decides which part of a card goes into which field of your note type. Choose `<disabled>` to leave a part out.

| Part | What it is |
|---|---|
| **Sentence** | The sentence, with your word in bold |
| **Word** | The word in its dictionary form. For German and Dutch verbs that split up, the whole verb |
| **Definition** | The definition from [Group 1](dictionaries.md#choose-which-dictionaries-are-asked) |
| **Definition#2** | The definition from [Group 2](dictionaries.md#two-groups-two-definitions) |
| **Sentence audio** | The sentence, cut from your audiobook. If you disable it, the clip goes to the end of the **Sentence** field instead |
| **Word audio** | The recording of the word from Forvo or Wiktionary. Turn one of them on in [Sources](dictionaries.md#pronunciations) |

**Preview in AnkiDroid** opens your deck in AnkiDroid's card browser.

## Cards waiting to be sent

Every card is saved in the app first and then sent to Anki. If Anki can't be reached, for example because your computer is off, the card waits and is sent when the connection is back. After three failed tries the app stops trying by itself; **Retry now** on the Anki status page tries again.

## The Anki status page

Tap the coloured dot at the top of any page.

<img src="images/anki-status.png" width="260" alt="The Anki status page: connected, configuration good, nothing waiting">

| Part | What it shows |
|---|---|
| **AnkiDroid** or **AnkiConnect** | Whether Anki answers, how fast, and how reliable it was in the last 30 minutes. **Check now** tries again. If access is missing, a button here grants it |
| **Anki configuration** | Whether your deck, note type and fields exist in Anki. **Re-check** looks again after you changed something there |
| **Outbox** | Cards waiting to be sent, failed, or kept only in the app |
| **Last note added** | Your newest card, with a button to open it |
| **Tracking data** | How many cards the [word colours](word-colours.md) are based on. **Refresh now** reads them again |
| **Transcripts** | How many chapters have a transcript, have none, or have one that is older than the audio |
| **Fix-it** | Shortcuts for common problems, such as Android's battery settings for the app and AnkiDroid |

| Dot | Meaning |
|---|---|
| Green | Connected, and everything is set up |
| Amber | Connected, but the deck, note type or a field is missing in Anki |
| Red | Anki can't be reached |
| Grey | Still checking, or sending to Anki is turned off |
