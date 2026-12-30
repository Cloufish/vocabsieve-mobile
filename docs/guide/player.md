# The audiobook player

[Guide](README.md) · Previous: [The library](library.md) · Next: [The e-book reader](reader.md)

<img src="images/player.png" width="260" alt="The player: the book's title, its transcript with the current line under a yellow marker, and the controls at the bottom">

## The transcript

The line being spoken is under a yellow marker, and the text scrolls along with it. On the left are the times.

| Do this | What happens |
|---|---|
| Tap a word | Looks it up. See [Looking up words](looking-up-words.md) |
| Press and hold a word, then drag | Selects several words of the same line and looks them up as a phrase |
| Tap a line's time | Plays from that line |
| Scroll | Reads ahead or back while the audio goes on. **Follow** brings you back to the current line; after a few seconds the text [follows again by itself](settings.md#player) |

Blue and amber words are explained in [Word colours](word-colours.md). The screen stays on while the audio plays.

## The controls

<img src="images/player-controls.png" width="420" alt="The controls: a slider with the times, and below it speed, previous line, back, play, forward, next line, bookmark and repeat">

| Control | What it does |
|---|---|
| **Slider** | Moves within the chapter |
| **Time on the right** | Tap it to switch between the chapter's length, the time left in the chapter and the time left in the book. The time left takes your speed into account |
| **1x** | Playback speed, from 0.5 to 3.0. This book keeps the speed you choose |
| **Previous line**, **Next line** | Jump from sentence to sentence |
| **Back**, **Forward** | Skip by the [skip interval](settings.md#player), 15 seconds unless you change it |
| **Bookmark** | Keeps the current line |
| **Repeat** | Plays the current line over and over, until you tap it again or move to another place |

Playback goes on when you leave the app. Use the controls in Android's notification or on the lock screen, or your headset. The notification also has a bookmark button.

After a pause, the player goes back a little so you can pick up the thread: 2 seconds after a short break, 5 after a minute, 10 after an hour. You can [turn this off](settings.md#player).

<img src="images/player-speed.png" width="260" alt="The speed window with buttons from 0.75 to 2.0 and a slider">

## Chapters

Tap the book's title at the top to see its chapters, each with its start time and whether it has a transcript. Tap one to go there.

<img src="images/player-chapters.png" width="260" alt="The chapter list of Effi Briest with six chapters and their start times">

## The ⋮ menu

<img src="images/player-menu.png" width="260" alt="The player's menu">

| Item | What it does |
|---|---|
| **Hide transcript**, **Show transcript** | Shows only the cover, for listening without reading along |
| **Deck for this book…** | Sends this book's cards to [a deck of its own](anki.md#a-deck-for-each-book) |
| **Bookmarks** | Lists the lines you kept |
| **Find in transcript** | Searches the current chapter |
| **Transcript timing…** | Corrects a transcript that runs early or late |
| **Rate on Hardcover…**, **About this book…** | Only with [Hardcover](goals-and-hardcover.md#hardcover) connected |
| **Pause after each line** | Stops after every sentence so you can repeat it aloud. Tap play for the next one. It ends when you leave the book, or when you tap **Turn off** under the controls |

### Bookmarks

<img src="images/player-bookmarks.png" width="260" alt="Two bookmarks, each with its sentence, chapter and time">

Bookmarks are a way to collect sentences while you are busy, and make the cards later. Tap a bookmark to open the full card for its line. Delete one with **Delete** or by swiping it away.

You can also bookmark with a headset: turn on [Headset "next" button mines the current sentence](settings.md#player). Pressing "next" then keeps the current line instead of skipping.

### Find in transcript

Type a word or part of one. Capitals and accents don't matter, so `uber` finds *über*. Tap a result to play from that line.

<img src="images/player-find.png" width="260" alt="Searching a chapter for zimmer, with one line found">

### Correct the transcript's timing

If a line lights up before you hear it, move the text later; if it lights up after, move it earlier. The buttons move it by 0.1 or 0.5 seconds, up to 10 seconds either way. **Reset** undoes it. Leave the audio playing while you adjust. The correction applies to this book only, and the audio on your cards is cut with it too.

<img src="images/player-timing.png" width="260" alt="The Transcript timing window with buttons for 0.1 and 0.5 seconds earlier and later">

## Books without a transcript

A chapter without an `.srt` file shows the name of the file it looked for, and a button **Mine this moment**. The button makes a card from the last 10 seconds of audio ([adjustable](settings.md#player)). Type the sentence you heard and the word yourself. Such cards get the extra tag `vs-unverified`, so you can find and check them in Anki.

## When the book ends

The book moves to **Finished** in the library. With Hardcover connected, the player offers to rate it and shows the next book in the series.
