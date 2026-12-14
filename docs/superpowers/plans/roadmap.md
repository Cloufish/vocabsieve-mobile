# VocabSieve Mobile roadmap

The order of milestones, as the user set it on 2026-12-13.

| # | Milestone | Status |
|---|---|---|
| A1 | Android foundation: library, SRT, player with live transcript | done |
| A2 | AnkiConnect client and Status page | done |
| A3 | Mining: sheet, lookups, clip cutting, outbox | done |
| A4 | Local dictionaries (all formats) and the Sources tab | done |
| — | Library: tabs, multi-select, mark finished, progress, search, refresh, online covers, app icon | done |
| A5 | Profiles and languages (de, fr/es/it/ru packs, ja/zh selection, basic for others) | done |
| A6 | Remaining settings tabs (General, Processing, Network, Interface, Misc, Player additions), Forvo pronunciation, frequency lists, built-in fr/es/it/ru word forms | done |
| A7 | Tracking-based word colouring and the Tracking tab | done |
| A7b | Library: collections from folders, favourites listed first | done |
| — | Direct connection to AnkiDroid (0.9); AnkiConnect becomes optional | done |

The direct connection came after A7b at the user's request: Google Play Protect removed AnkiConnect Android 1.15 from the phone. Design: spec §6.7.

## Requirements recorded for A7b (user request, 2026-12-14)

- **Collections.** Books that share a parent folder form a collection named after that folder, for example "Die Tribute von Panem" with its volumes inside. No setup: the folder structure decides.
  - A collection shows as one Library row with its name, a cover, the number of books and how many are finished. Tapping it opens the list of its books, in natural order.
  - The nearest parent folder counts. A library folder itself is never a collection, and neither is a folder holding a single book.
  - Search finds books inside collections and collections by name.
- **Favourites.** A star on each book marks it as a favourite.
  - Favourites are listed first, directly visible at the top of the list, even when the book belongs to a collection. The book also stays in its collection, where it comes first too.
  - Multi-select can add or remove several at once. Favourites survive rescans and app updates.

The e-book reader (A8: EPUB, MOBI, PDF) was removed from the plan at the user's request on 2026-12-14.
