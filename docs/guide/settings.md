# All settings

[Guide](README.md) · Previous: [Profiles and languages](profiles-and-languages.md) · Next: [Troubleshooting](troubleshooting.md)

Open Settings with the sliders icon at the top right of the library. The search box at the top finds any setting by name, and by related words: `dark` finds **Theme**, and `rewind` finds the skip and resume settings.

In the tables below, **P** marks a setting that each [profile](profiles-and-languages.md) has for itself. All others are shared.

[Profiles](#profiles) · [General](#general) · [Sources](#sources) · [Manage local resources](#manage-local-resources) · [Processing](#processing) · [Anki](#anki) · [Tracking](#tracking) · [Player](#player) · [Interface](#interface) · [Hardcover](#hardcover) · [Network](#network) · [Misc](#misc) · [About](#about)

## Profiles

Add, edit, delete and rename profiles. See [Profiles and languages](profiles-and-languages.md).

## General

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Target language** | P | The language you are learning. Change it by editing the profile | The profile's language |
| **Bold selected word** | P | Puts the word in bold in the sentence on your card | On |
| **Translate to** | P | The language for translations. Change it by editing the profile | English |
| **Web lookup** | P | The website that opens when you tap the arrow next to the word on [the full card](looking-up-words.md#the-full-card): **English Wiktionary**, **Wiktionary in the language itself**, **Google**, **Google Images** or **Custom**. For **Custom**, enter an address with `@@@@` where the word goes, such as `https://www.duden.de/suchen/dudenonline/@@@@` | English Wiktionary |
| **Forvo audio format** | P | The file type of Forvo recordings. Choose mp3 if you also review your cards on an iPhone or iPad | ogg |

## Sources

Explained in [Choose which dictionaries are asked](dictionaries.md#choose-which-dictionaries-are-asked).

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Group 1** | P | The dictionaries for the definition, in the order they are asked | Wiktionary (English) |
| **Group 2** | P | The dictionaries for a second definition, with a switch | Empty and off |
| **Available** | | Everything you can add to a group | |
| **Pronunciation** | P | Which sources are asked for recordings: **Forvo** and **Wiktionary audio** | Both off |
| **Lemmatization** | P | [Which form of the word](dictionaries.md#dictionary-forms) recordings are looked up by | Lemma first |
| **Forvo API key** | | Your key from [api.forvo.com](https://api.forvo.com). **Show** reveals it | Empty |

## Manage local resources

| Item | What it does |
|---|---|
| **Import dictionary…** | [Imports a dictionary](dictionaries.md#import-your-own-dictionary) from files on your phone |
| **Find dictionaries for …** | Lists [free dictionaries to download](dictionaries.md#download-a-free-dictionary) |
| **Installed dictionaries** | Your dictionaries. **Only** *language* keeps one to that language's profiles, and **Delete** removes it |
| **Conjugations** | Imports a Migaku `conjugations.json`, which helps to find the [dictionary form](dictionaries.md#dictionary-forms) of verbs |
| **Cognates** | Downloads a list of words that resemble one in a language you know, for [colours by score](word-colours.md#cognates) |

## Processing

Explained in [Adjust how a dictionary is shown](dictionaries.md#adjust-how-a-dictionary-is-shown).

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Word preprocessing rules** | P | Change a word before it is looked up | None |
| **Dictionary processing** | | For each dictionary: **Lemma policy**, **Display mode**, **Skip top lines** and **Collapse newlines** | Default, Markdown-HTML, 0 and 0 |

## Anki

Explained in [Anki](anki.md).

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Enable sending notes to Anki** | | Turns the connection on or off. Cards made while it is off stay in the app | On |
| **Connection** | | **AnkiDroid** on this phone, or **AnkiConnect** for Anki on a computer | AnkiDroid |
| **AnkiConnect API** | | The address of AnkiConnect. Only shown with that connection | `http://127.0.0.1:8765` |
| **Deck** | P | Where new cards go. A book can have [its own deck](anki.md#a-deck-for-each-book) | Empty |
| **Default tags** | P | Tags for every card, separated by spaces | `vocabsieve` |
| **Note type** | P | The Anki note type for new cards | `vocabsieve-notes`, or the one for the language |
| **Use default note type** | P | Creates that note type in AnkiDroid and maps all fields | |
| **Field mapping** | P | Which part of a card goes into [which field](anki.md#fields) | Sentence, Word and both definitions mapped |
| **Preview in AnkiDroid** | | Opens the deck in AnkiDroid | |

## Tracking

Explained in [Word colours](word-colours.md). Everything here belongs to the profile.

| Setting | What it does | Default |
|---|---|---|
| **Colour words in the transcript** | Colours words by how well you know them, in the player and the reader | On |
| **Colour words by** | **Anki cards** or **Score** | Anki cards |
| **Deck** | Only cards in this deck and the decks under it count | All decks |
| **Mature notes**, **Young notes**, **Other notes** | The Anki searches that sort your cards | `prop:ivl>=14`, `prop:ivl<14 is:review`, `deck:*` |
| **Match fields** | Which fields of a note type hold the word and the sentence | Recognised by name |
| **Known languages** | Languages you know, for cognates | `en` |
| **Known data lifetime** | Seconds until your cards are read again from Anki | 1800 |
| **Known threshold score** | Points a word needs to count as known | 100 |
| **Known threshold score (cognate)** | The same for cognates | 25 |
| **Score: …** | Points for lookups and cards | 15, 70, 30, 40 and 20 |

## Player

| Setting | | What it does | Default | Range |
|---|:---:|---|---|---|
| **Library folders** | P | The folders your books are in. **Remove** takes a folder out of the app, and leaves its files alone | None | |
| **Download missing covers** | | Searches Apple Books and Open Library for [covers](library.md#covers) | On | |
| **Skip interval** | | How far the back and forward buttons jump | 15 s | 5–60 s |
| **Default speed** | | The speed of books you haven't set a speed for | 1.0x | 0.5–3.0x |
| **Go back a little when resuming** | | Goes back 2 seconds after a pause of 10 seconds or more, 5 after a minute, 10 after an hour | On | |
| **Skip silences** | | Shortens long pauses in the narration. The audio on cards stays complete | Off | |
| **Pause after tapping a word** | | Pauses while you look a word up | On | |
| **Play on after the lookup closes or the card is added** | | Goes on playing afterwards. Needs the setting above | On | |
| **Go back to the word's line after the lookup** | | Plays the line again from its start, if the book was playing when you tapped | On | |
| **Follow playback again after scrolling the transcript** | | When the text returns to the current line by itself. With **Only on Follow** it waits until you tap **Follow** | 5 s | 3, 5, 10 or 30 s |
| **Transcript font** | | The font of transcripts and e-books. The app comes with Literata. The other fonts are sold by their makers: tap **Add file…** and pick the `.ttf` or `.otf` file you own. Until then, a similar font from your phone is used | App default | |
| **Daily listening goal** | P | Minutes per day. See [Daily goal](goals-and-hardcover.md#daily-goal) | None | 5–120 min |
| **Remind me in the evening if the goal isn't reached** | | A notification at the hour you choose | Off | 18:00–22:00 |
| **Webhook when the goal is reached** | P | An address that gets [a message](goals-and-hardcover.md#webhook) once a day | Empty | |
| **Clip padding** | P | Extra audio before and after the sentence on a card. Raise it if words are cut off | 0 ms | 0–1000 ms |
| **"Mine this moment" length** | | How much audio goes on a card from a [book without a transcript](player.md#books-without-a-transcript) | 10 s | 5–60 s |
| **Headset "next" button mines the current sentence** | | "Next" on your headset [bookmarks](player.md#bookmarks) the current line instead of skipping, so you can make the card later | Off | |

## Interface

<p>
  <img src="images/interface.png" width="260" alt="The Interface page: theme, colours, text size">
  <img src="images/reader-dark.png" width="260" alt="The reader in the dark theme">
  <img src="images/reader-paper.png" width="260" alt="The reader in Paper colours">
</p>

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Theme** | | **Light**, **Dark**, or **Auto** to follow the phone | Auto |
| **Material You colours** | | Uses the colours of your wallpaper. Needs Android 12 or later | Off |
| **Colours** | | **Ink**, **Paper** (a warm background, easy on the eyes for long reading), **Teal**, **Green**, **Orange**, **Red** or **Purple**. Not used while Material You is on | Ink |
| **Text size** | | 80% to 160%, for transcripts, e-books and the full card | 100% |
| **Allow editing definitions** | P | Shows **Edit definition** on the full card | On |

## Hardcover

Explained in [Goals and Hardcover](goals-and-hardcover.md#hardcover).

| Setting | What it does | Default |
|---|---|---|
| **Hardcover API token** | Connects your account. **Get a token** opens Hardcover's website, and **Check** tests the token | Empty |
| **Put books I haven't started on Want to Read** | Adds every new book in your library to that shelf | Off |
| **Pause books left alone for 30 days** | Moves them to **Paused** until you go on | On |

## Network

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Lingva URL** | P | Only used with **Google Translate** in [Sources](#sources). [Lingva](https://github.com/thedaviddelta/lingva-translate) is a server that asks Google for you, so Google doesn't see your phone. You need one of your own, because no public server works at the moment. If the box is empty, the app asks Google directly | Empty |

**Test** looks up the word *Haus* on the server. If the app came from Google Play, Google Translate only works with a Lingva server.

## Misc

| Setting | | What it does | Default |
|---|:---:|---|---|
| **Capitalize first letter** | P | Starts the sentence on your card with a capital letter | Off |
| **Reset settings** | | Puts the settings of all profiles back to their defaults. Keeps your profiles, library folders, Forvo key, Hardcover connection, cards, dictionaries, favourites and places in books. **It also erases your listening history and streak**, and the transcript timing of your books | |
| **Delete all user data** | | Erases everything the app has stored. You have to type `DELETE` first. Your books and the cards already in Anki stay | |

## About

Shows the version and links to the [privacy policy](../../PRIVACY.md), the [licence](../../LICENSE), the source code, and the libraries, data and fonts the app uses.
