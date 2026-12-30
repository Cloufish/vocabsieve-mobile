# Dictionaries and pronunciations

[Guide](README.md) · Previous: [Looking up words](looking-up-words.md) · Next: [Anki](anki.md)

Definitions can come from the internet, from dictionaries on your phone, or both. A new profile uses the English Wiktionary online, so you can start right away. Dictionaries on the phone answer faster and work offline.

## Download a free dictionary

Open **Settings → Manage local resources** and tap **Find dictionaries for** your language. The list depends on your profile's language and the language you translate to.

<p>
  <img src="images/download-dictionaries.png" width="260" alt="Free dictionaries for German, with their sizes and licences">
  <img src="images/import-dictionary.png" width="260" alt="The import window, where you can change the dictionary's name">
</p>

| Dictionary | What it contains |
|---|---|
| **Wiktionary, full entries** | Definitions with grammar and examples. `de→en` explains German words in English, `de→de` in German |
| **Wiktionary, short glosses** | Translations, listed under each meaning. The meanings themselves are described in the language you are learning |
| **Wiktionary, pronunciation (IPA)** | How words are pronounced, in phonetic script |
| **FreeDict** | A translation dictionary. Exists for fewer languages |

1. Tap **Download**. Downloads run one at a time.
2. Give the dictionary a name you will recognise and tap **Import**. A large one takes a few minutes. You can use the app meanwhile, or tap **Cancel** to stop.
3. [Add it to a group](#choose-which-dictionaries-are-asked). Importing alone doesn't use it yet.

## Import your own dictionary

Tap **Import dictionary…** and pick the files. The app recognises:

| Format | Files |
|---|---|
| StarDict | `.ifo`, `.idx` and `.dict` together, also compressed (`.dict.dz`, `.idx.gz`), and `.syn` if there is one |
| MDict | `.mdx`, with its `.mdd` files if you have them |
| Lingvo DSL | `.dsl` or `.dsl.dz` |
| Yomitan | `.zip` |
| JSON | `.json` |
| Tables | `.csv`, `.tsv` or `.txt` |

Pick all the files of one dictionary at once. A dictionary belongs to the language of the profile that is active when you import it. If a dictionary with the same name exists, the app asks before replacing it.

**Installed dictionaries** lists what you have. **Only German** keeps a dictionary to that language's profiles; turn it off to offer it in all profiles. **Delete** removes the dictionary from the app, not the file you imported.

## Choose which dictionaries are asked

Open **Settings → Sources**.

<img src="images/sources.png" width="260" alt="The Sources page: two dictionaries in Group 1, one in Group 2, and the pronunciation sources">

**Group 1** gives the definition. Its dictionaries are asked in order, and the first one that knows the word wins. Change the order with the arrows. ⋮ moves a dictionary to the other group or removes it from the group. Put a dictionary from your phone first and **Wiktionary (English)** last, and the internet is only asked for words your own dictionary doesn't know.

Everything you can add is under **Available**:

- the dictionaries you imported
- **Wiktionary (English)**: definitions in English for words of any language, over the internet
- **Google Translate**: a translation, over the internet. The app sends the word to Google through an address that Google doesn't officially offer to apps, so it may stop working. If you run your own [Lingva server](settings.md#network), the app can ask that instead

A dictionary marked **(not installed)** is in the group, but not on your phone. The app skips it.

### Two groups, two definitions

A card can hold two definitions, for example one in the language you are learning and a translation. Add dictionaries to **Group 2** for the second one. The first dictionary you add turns the group on, and the switch turns it off again without emptying it. The second definition goes into the card's **Definition#2** [field](anki.md#fields).

## Dictionary forms

Books contain *dachte*, *Häuser* and *l'arbre*; dictionaries list *denken*, *Haus* and *arbre*. The app looks up the dictionary form for you in the languages listed under [Profiles and languages](profiles-and-languages.md#what-each-language-gets).

There are four ways to look a word up. *Lemma* means dictionary form:

| Choice | What is looked up |
|---|---|
| **Lemma first** | The dictionary form, then the word as written. This is the default |
| **Original first** | The word as written, then the dictionary form |
| **Lemma only** | Only the dictionary form |
| **Original only** | Only the word as written |

- For **a dictionary**, choose it as **Lemma policy** under [Processing](#adjust-how-a-dictionary-is-shown).
- For **recordings**, choose it as **Lemmatization** in **Settings → Sources**.
- For **a single word**, turn off **Look up the dictionary form** in [the full card](looking-up-words.md#the-full-card).

**Conjugations**, in **Manage local resources**, helps with verb forms the app doesn't know. Import a `conjugations.json` made for Migaku; its rules are used when none of your imported dictionaries has the word.

**Cognates**, on the same page, is about [word colours](word-colours.md#cognates).

## Pronunciations

The app can add a recording of the word to your cards. Turn on one or both in **Settings → Sources → Pronunciation**:

- **Wiktionary audio**: free, no key needed.
- **Forvo**: many more words and speakers. It needs your own API key from [api.forvo.com](https://api.forvo.com), a paid service. Paste the key under **Forvo API key**.

The recordings then show up in [the full card](looking-up-words.md#the-full-card), and the first one is selected. For a recording to reach Anki, **Word audio** has to be [mapped to a field](anki.md#fields).

## Adjust how a dictionary is shown

**Settings → Processing** is for dictionaries that look untidy. Everything here is optional.

<img src="images/processing.png" width="260" alt="The Processing page with word rules and the settings of one dictionary">

**Word preprocessing rules** change a word before it is looked up. Each rule replaces a pattern (a [regular expression](https://en.wikipedia.org/wiki/Regular_expression)) with something else, from top to bottom. For example, the pattern `^\d+` with an empty replacement removes numbers in front of a word. A rule that is invalid, too slow or would leave nothing of the word is skipped.

**Dictionary processing** has these options for each dictionary:

| Option | What it does | Default |
|---|---|---|
| **Lemma policy** | [Which form of the word](#dictionary-forms) this dictionary is asked for | **Default**, which means Lemma first |
| **Display mode** | How the dictionary's text is shown: **Raw**, **Plain text**, **Markdown**, **Markdown-HTML** or **HTML** | Markdown-HTML |
| **Skip top lines** | Leaves out this many lines at the start, such as a repeated headword | 0 |
| **Collapse newlines** | Reduces longer runs of empty lines to this many | 0, which is off |

<img src="images/processing-dictionary.png" width="260" alt="The options for one dictionary: lemma policy, display mode, skip top lines and collapse newlines">

**Clean HTML (Not implemented)** does nothing yet.
