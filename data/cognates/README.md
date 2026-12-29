# Cognate lists

Words of German, French, Spanish, Italian and Russian that have a cognate in another language. VocabSieve Mobile downloads the list for your language if you ask it to, in **Settings → Manage local resources**. The lists are not part of the app.

## Licence

These files are **not** under the app's GPL. They are derived from [CogNet v2.0](https://github.com/kbatsuren/CogNet) by Khuyagbaatar Batsuren, Gábor Bella and Fausto Giunchiglia, as processed by [FreeLanguageTools/CogNet-processing](https://github.com/FreeLanguageTools/CogNet-processing), and carry CogNet's licence: [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).

That means non-commercial use only, with credit, and changed versions under the same licence.

**Changes made:** kept only the languages the app supports, lowercased and merged the words, and sorted them.

## Format

`cognates-<language>.bin` is gzipped UTF-8 text with one word per line: the word, a tab, and the codes of the languages it has a cognate in, separated by `|`. The files are built by [`BuildCognates.java`](../../android/tools/BuildCognates.java).
