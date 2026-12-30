# The e-book reader

[Guide](README.md) · Previous: [The audiobook player](player.md) · Next: [Looking up words](looking-up-words.md)

The reader opens `.epub` files without copy protection. Lookups, word colours and cards work as in the player.

<p>
  <img src="images/reader.png" width="260" alt="The reader showing Kafka's Der Prozess with coloured words">
  <img src="images/reader-menu.png" width="260" alt="The reader's menu with bookmarks, search and text size">
</p>

## Reading

The whole book is one long scroll, with a line such as "Chapter 2 of 12" between chapters. The thin bar at the top shows how far you are. Your place is kept as you go.

- **Tap a word** to look it up. **Press and hold, then drag** to select a phrase.
- **Tap the title** to see the chapters and jump to one.
- The screen stays on while you read. It may turn off after 10 minutes without scrolling.

When you reach the last paragraph, the book is marked finished. With [Hardcover](goals-and-hardcover.md#hardcover) connected, the last page lets you rate it and shows the next book in the series.

## The ⋮ menu

| Item | What it does |
|---|---|
| **Add bookmark** | Keeps the paragraph at the top of the screen |
| **Bookmarks** | Lists your bookmarks. Tap one to go there |
| **Find in book** | Searches the whole book. Capitals and accents don't matter. Shows up to 200 places |
| **Deck for this book…** | Sends this book's cards to [a deck of its own](anki.md#a-deck-for-each-book) |
| **Rate on Hardcover…**, **About this book…** | Only with Hardcover connected |
| **Text size A− A+** | Makes the text smaller or larger in steps of 10%. This is the same setting as [Settings → Interface → Text size](settings.md#interface), so the player's transcript changes too |

To change the font, see [Transcript font](settings.md#player). The player and the reader share it.

## Cards from e-books

An e-book has no voice, so its cards have no sentence audio. Instead, the app can add a recording of the word:

- Turn on **Wiktionary audio** in **Settings → Sources**. It is free and covers many common words.
- Or turn on **Forvo**, which has more recordings and needs [your own key](dictionaries.md#pronunciations). Without a key, the reader shows a reminder. You can close it, also when you use Wiktionary audio instead.

## What isn't supported

- Books with copy protection (DRM), such as most books bought from large shops
- `.pdf`, `.mobi` and `.azw3` files. [Calibre](https://calibre-ebook.com) can convert `.mobi` and `.azw3` files without protection to `.epub`
- Pictures and page layout: the reader shows only the book's text
- Reading time isn't added to your [listening time](library.md#listening-time)
