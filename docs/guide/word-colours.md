# Word colours

[Guide](README.md) · Previous: [Anki](anki.md) · Next: [Goals and Hardcover](goals-and-hardcover.md)

Words in transcripts and e-books are coloured by how well you know them, so you see at a glance which ones are worth learning.

| Colour | Meaning |
|---|---|
| Blue | Not in Anki yet |
| Amber | In Anki, but still new or being learned |
| Plain | You know it: the card is mature |

The colours come from your own Anki cards and are off until the app has read them once. That happens by itself after Anki is connected; it can take a moment with a large collection.

All settings are in **Settings → Tracking** and belong to the active profile.

<img src="images/tracking.png" width="260" alt="The Tracking page: colours on, by Anki cards, with the deck and the three searches">

- **Colour words in the transcript** turns the colours on or off, also in e-books.
- **Colour words by** decides what counts as knowing a word: [Anki cards](#by-anki-cards) or a [Score](#by-score).

## By Anki cards

This is the default. A word takes the colour of its card. Word forms count as one word, so a card for *denken* also covers *dachte*.

A word that has no card of its own but appears in the sentence of one takes that card's colour. If you only want words with their own card to count, set the sentence to **Ignore** under [Match fields](#match-fields).

### Which cards count

**Deck** limits this to one deck and everything under it. Choose the parent deck of the language you are learning, so cards for other languages don't interfere.

Three searches divide the cards. They use [Anki's search language](https://docs.ankiweb.net/searching.html):

| Search | Default | What it means |
|---|---|---|
| **Mature notes** | `prop:ivl>=14` | Cards with 14 days or more between reviews. These words are plain |
| **Young notes** | `prop:ivl<14 is:review` | Cards you review more often. These are amber |
| **Other notes (new cards)** | `deck:*` | Everything else, such as cards you haven't studied yet. These are amber too |

Under each search you see how many notes it found. **Preview in Anki Browser** shows them in Anki. For a stricter idea of "known", raise the 14 in both searches, for example to 21.

### Match fields

Tells the app which field of each note type holds the word and which one the sentence. The app recognises the usual names (**Word** or **Term**, and **Sentence**, **Context** or **Example**). Set it yourself if your note type uses other names, for example `Vorderseite`. **Ignore** leaves a field out.

## By score

A word collects points and counts as known when it reaches a threshold. This is how the desktop VocabSieve does it. With this choice, blue means there is no trace of the word, amber that you looked it up or have a card for it, and plain that it reached the threshold.

| Setting | What it does | Default |
|---|---|---|
| **Known threshold score** | Points a word needs to count as known | 100 |
| **Known threshold score (cognate)** | Points a [cognate](#cognates) needs | 25 |
| **Score: lookup** | For looking the word up, at most once a day | 15 |
| **Score: mature Anki target word** | For a mature card about this word | 70 |
| **Score: mature Anki card context** | For being in the sentence of a mature card | 30 |
| **Score: young Anki target word** | For a young card about this word | 40 |
| **Score: young Anki card context** | For being in the sentence of a young card | 20 |

### Cognates

Cognates are words that resemble one in a language you already know, such as German *Haus* and English *house*. You learn them faster, so they need fewer points.

1. Enter the languages you know under **Known languages**, as two-letter codes with commas, such as `en, pl`.
2. Download the list for the language you are learning in **Settings → Manage local resources → Cognates**. There are lists for German, French, Spanish, Italian and Russian.

Cognates only matter when words are coloured by score. The lists come from [CogNet](https://github.com/kbatsuren/CogNet) and are free for non-commercial use.

## How often the app asks Anki

A card you add in the app counts right away. Changes made in Anki, such as reviews, are read again after 30 minutes. **Known data lifetime** changes that time, in seconds, and applies to both kinds of colours. To read everything now, tap the coloured dot at the top and then **Refresh now**.
