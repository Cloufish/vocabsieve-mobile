# The library

[Guide](README.md) · Previous: [Getting started](getting-started.md) · Next: [The audiobook player](player.md)

The library is the first screen. It opens on the books you have started, with the last one at the top.

<p>
  <img src="images/library.png" width="260" alt="The Started tab: the last book large, with the sentence it was left at under a yellow marker and a Play button, then more books with their progress">
  <img src="images/library-all.png" width="260" alt="The All tab: books in alphabetical order, one of them a collection of three books">
</p>

## At the top of the screen

| | What it does |
|---|---|
| **German ▾** | The active profile. Tap it to switch to another, add one or manage them |
| **Coloured dot** | The connection to Anki. Green: ready. Amber: connected, but a setting needs attention. Red: not reachable. Grey: still checking, or Anki is turned off. Tap it for [Anki status](anki.md#the-anki-status-page) |
| **Magnifying glass** | Search your books by title or collection. Capitals and accents don't matter |
| **↻** | Look for new books in your folders. Pulling the list down does the same |
| **Sliders** | Settings |

## The tabs

| Tab | What is in it | Order |
|---|---|---|
| **New** | Books you haven't opened | By name, with collections |
| **Started** | Books you are in the middle of | Last used first |
| **Finished** | Books you finished | Last finished first |
| **All** | Everything | By name, with collections |

A book moves to **Finished** by itself when you reach its end.

## Continue where you stopped

The book you used last is shown large, with the sentence you stopped at. Tap **Play** to play on from there, or **Read on** for an e-book. Tap the book itself to open it without playing.

## What a row tells you

- **With transcript**, **No transcript** or **2 of 3 transcripts**: how many chapters have an `.srt` file. **1 older than the audio** means the `.mp3` was changed after its transcript was made, so the two may not match.
- **E-book**: an `.epub` file.
- **2h 01m / 3h 30m · 58%**: how far you are.
- **✓ Finished**: you reached the end, or marked it finished.
- **★ 4.1**: the book's average score on Hardcover, if you [connected it](goals-and-hardcover.md#hardcover). Finished books also show **Your rating**, or a **Not rated yet** button to rate them.

## Collections

Books in a shared folder appear as one row with a folder badge, such as "Grimms Märchen, 3 books". Tap it to open the collection. In **Started** and **Finished**, books are always listed one by one.

## Favourites

Tap the star on a book to keep it at the top of its tab, under **Favourites**.

## Change several books at once

Press and hold a book to select it, then tap others to add them.

<img src="images/library-select.png" width="260" alt="One book selected, with the actions above the list">

| Action | What it does |
|---|---|
| **Select all**, **Cancel** | Select everything in the tab, or stop selecting |
| **Mark finished**, **Mark unfinished** | Move books to **Finished** or back. Your place in the book is kept |
| **Add to favourites**, **Remove from favourites** | The same as the star |
| **Rate on Hardcover**, **About this book**, **Did not finish** | Only with one book selected and Hardcover connected. See [Hardcover](goals-and-hardcover.md#hardcover) |

## Covers

The app uses the first of these it finds:

1. `cover.jpg`, `cover.png`, `folder.jpg` or `folder.png` in the book's folder
2. the picture inside the first `.mp3`, or inside the `.epub`
3. a cover found online, through Apple's iTunes search and Open Library

The online search sends the book's title, with its collection or author. Turn it off with [Download missing covers](settings.md#player). A book that isn't found is tried again after a week. If the wrong cover turns up, put your own `cover.jpg` in the book's folder.

## Listening time

The line under the profile's name shows today's listening time, the cards you added and your streak. The seven squares are the last seven days, with today outlined. If you set a [daily goal](goals-and-hardcover.md#daily-goal), a bar shows how close you are.

Tap the line to see your year:

<p>
  <img src="images/statistics.png" width="260" alt="The Listening window: a year of days shaded by listening time, with averages, streaks and card counts">
  <img src="images/cards-added.png" width="260" alt="The Cards added list, grouped by day">
</p>

- Each square is a day. A darker square means more listening: under 15 minutes, up to 30 minutes, up to an hour, or more. Swipe sideways to go back a whole year.
- **Daily average** and **Days listened** tell you how regularly you listen.
- A day counts towards your streak from 1 minute of listening.
- **See cards** lists the newest 200 cards you made, by day. Tap one to open it in Anki.

The time is real time spent playing, so an hour of audio at double speed counts as half an hour. Reading e-books isn't counted. The history belongs to the active profile and goes back 400 days.

## When a folder can't be read

Android sometimes withdraws an app's access to a folder, for example after you move it or change the memory card. The library then shows a message with **Re-add**, which lets you pick the folder again, and **Remove**. Your places in the books are kept when you add the same folder back.
