# A7b deferred items and rulings

Milestone A7b covers collections from folders and favourites in the Library. It was finished on 2026-12-14 on `feat/collections`, as version 0.8.0.

## Emulator check (2026-12-14)
- **Upgrade from 0.7.0:** the database went to version 7, and the word data was kept.
- **Collections:** the row, its cover, the order inside (1, 2, 10), Back, search, rotation and a long press that selects all books work.
- **Favourites:** starring works at the top of a 46-book library and in the middle of it. A favourite is still there after its folder is removed and put back.
- **Looks:** light and dark mode, and the selection buttons with text at 1.8×.

Not checked: TalkBack, and a library of several hundred books on a device.

## Rulings
The nine planning rulings are in `2026-12-14-plan-a7b-collections.md`. These came later:
1. **In a search on All, matching collections stand above the favourites.** Cost if wrong: the order of a few rows.
2. **The heading above the remaining books is "Other books",** because "All books" was wrong on the other tabs and in a search. Cost if wrong: one word.
3. **A favourite at the top names its collection on All too.** Otherwise "Band 1" says too little. Cost: one more line in the row.
4. **Opening, changing or closing the search clears the selection,** so an action can't change a book that isn't shown. Cost: a selection can't be built up over several searches.
5. **Task 2 and the whole branch had one review together,** because the milestone is small. Cost if wrong: one reviewer fewer saw Task 2.

## Deferred
- An audiobook split into "CD1" and "CD2" folders shows as a collection.
- Online covers are searched by the book's folder name only. A volume called "Band 1" may get the wrong cover; adding the collection's name to the search would help.
- The test for tapping the star twice quickly may also pass without the lock it is meant to check.

## Result
All 963 unit tests pass. The release APK is 12,611,318 bytes. The last one-line fix (Back in the collection's header clears the selection first) came from the final check and has its own test.

## 0.8.1: own signing key (2026-12-14)
- Releases are signed with a dedicated key. It is kept outside the repository, in `vocabsieve-mobile-key` next to it, and is never committed. Without that folder, builds use the local debug key.
- `android/tools/sign-release.sh OUTPUT.apk` builds the file to install. It adds the proof that the new key replaces the debug key, so an installed app is updated and keeps its data. Plain `assembleRelease` output lacks that proof.
- Checked on the emulator: 0.8.1 installed over 0.8.0 with favourites and positions kept.
- Debug builds keep the debug key, so they can't be installed over a release any more.
