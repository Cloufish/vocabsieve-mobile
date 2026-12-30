# Goals and Hardcover

[Guide](README.md) · Previous: [Word colours](word-colours.md) · Next: [Profiles and languages](profiles-and-languages.md)

## Daily goal

Set a number of minutes in **Settings → Player → Daily goal**. The library then shows how far you are, such as "19 min of 30", with a bar below it. Each profile has its own goal.

<img src="images/daily-goal.png" width="260" alt="The daily goal, the reminder times and the webhook in the Player settings">

When you reach the goal, the app says so once that day: as a message if the app is open, or as a notification if you are listening in the background.

Your streak doesn't depend on the goal. A day counts from 1 minute of listening. The library's [listening window](library.md#listening-time) shows your history.

### Evening reminder

**Remind me in the evening if the goal isn't reached** sends a notification at the hour you choose, from 18:00 to 22:00. Nothing comes on days when you have already reached the goal. Android asks for permission to show notifications.

### Webhook

This is for people who automate things with tools such as [n8n](https://n8n.io), Home Assistant or Zapier. Enter an address under **Webhook when the goal is reached**, and the app sends it a message once a day when you reach the goal:

```json
{
  "event": "daily_goal_reached",
  "date": "2026-12-30",
  "profile": "German",
  "language": "de",
  "listened_minutes": 31,
  "goal_minutes": 30,
  "cards_today": 8,
  "streak_days": 9
}
```

It is a `POST` request with JSON. If it fails, the app tries again after five minutes. **Send a test** sends `{"event": "test", "date": …}` right away. The address belongs to the active profile.

## Hardcover

[Hardcover](https://hardcover.app) is a website for keeping track of books, similar to Goodreads. Connecting it is optional. When it is connected, the app keeps your shelves up to date while you listen and read.

### Connect it

<img src="images/hardcover.png" width="260" alt="The Hardcover page: token, the permissions it needs and two switches">

1. Open **Settings → Hardcover** and tap **Get a token**. Hardcover's website opens with the needed permissions already ticked.
2. Create the token and copy it.
3. Paste it under **Hardcover API token** and tap **Check**. The app shows whose token it is.

The token is like a password for your Hardcover account, so don't share it. It is stored only on your phone. Tokens expire; if the app says that Hardcover refused the token, create a new one.

| Permission | What the app uses it for |
|---|---|
| `read:me` | See whose token it is |
| `read:me:content` | Read your shelves, ratings and reading progress |
| `read:catalog` | Find books, book info and series |
| `read:library` | Find your copy of a book |
| `write:library` | Rate books, move them between shelves, set read dates and upload how far you are |
| `write:reviews` | Save your review text |
| `read:goals` | Show your reading goal in the library |

If you leave one out, only that part stops working.

### What happens by itself

| When | On Hardcover |
|---|---|
| You start a book | It goes on **Currently Reading** |
| You go on listening or reading | Your progress in percent is updated. It only ever moves forward |
| You haven't opened a started book for 30 days | It moves to **Paused**, and back when you go on. **Pause books left alone for 30 days** turns this off |
| You finish a book | It is marked **Read**, with the day you finished it |
| You add books to the library | Nothing, unless you turn on **Put books I haven't started on Want to Read** |

The app never moves a book backwards. A book you marked Read or Did Not Finish on Hardcover stays that way.

### Rate and review

Open the player's or reader's ⋮ menu and choose **Rate on Hardcover…**, or select a book in the library. When you finish a book, the app offers it by itself.

- Tap a star to rate. Tap the same star again to take off half a star.
- Write a review if you like. Doing it in the language of the book is good practice.
- Check that the book is the right one. If not, tap **Not this book?** and search for it. The app remembers your choice.
- **Save** also marks the book as read.

**About this book…** shows what Hardcover knows about it: its rating, series, length and genres. The library shows each book's average rating, and your yearly reading goal if you set one on Hardcover.

**Did not finish** appears when you select a book in the library. It moves the book to that shelf.

### If the wrong book is found

The app searches by title. For audiobooks that is the name of the book's folder, with the collection's name as the series. E-books carry their own title, author and ISBN.

- Give the folder the book's plain title, without the narrator, year or file format.
- Or open **Rate on Hardcover…**, tap **Not this book?** and pick the right one.

### What is sent

Your token, the titles and authors of your books, their shelves, dates and progress, and the ratings and reviews you write. Nothing is sent without a token. The [privacy policy](../../PRIVACY.md) has the details.
