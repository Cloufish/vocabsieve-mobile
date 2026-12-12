# Plan 1 — PC Transcriber Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a Windows command-line tool. It watches the user's Syncthing audio folders and writes a sentence-segmented, word-timed, lemmatized `X.vsieve.json` (plus `X.srt`) next to every `X.mp3`.

**Architecture:** A small Python package, `vsieve_transcriber`, made of pure, separately tested stages:
1. ASR: faster-whisper produces words with timings.
2. Sentence splitting: those words become sentence segments.
3. Lemmatization: spaCy adds lemmas and joins separable verbs.
4. Output: the transcript is serialised to the v1 JSON format and to SRT, then written atomically.

A queue scanner finds pending or stale mp3s, and a CLI runs it once or in a loop. Heavy dependencies (faster-whisper, spaCy) sit behind small interfaces, so unit tests use fakes.

**Tech Stack:** Python 3.12 (managed by uv), faster-whisper (CTranslate2, CUDA), spaCy 3 + `de_core_news_lg`, pytest.

**Spec:** `docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md` (§6.1 is the part this plan implements).

**This is plan 1 of 6.** The spec covers independent subsystems, so each milestone in spec §10 gets its own plan, written when the previous one ships:
1. **PC transcriber (this plan)**
2. Android player, library and live transcript view
3. AnkiConnect client and Status page
4. Mining sheet, dictionaries (all formats), clip cutting, outbox
5. All settings tabs
6. Tracking-based word colouring

The transcript format defined here is the contract plans 2–6 consume, so it's frozen once this plan ships.

## Global Constraints

- Output file: `X.vsieve.json` next to `X.mp3`, UTF-8, `"version": 1`.
- JSON shape (exact keys): `version`, `source{file,size,duration}`, `language`, `model`, `segments[{start,end,text,words[{w,start,end,lemma?}]}]`. Times are in seconds, rounded to 2 decimals.
- `language` default `"de"`. Model default `"large-v3"`. Device default `"cuda"`.
- Segments must be whole sentences. A German abbreviation (`z. B.`, `Dr.`, `usw.`) or an ordinal (`3.`) never ends a sentence.
- Separable verbs: the verb and its particle both get the joined lemma (`fängt … an` → `anfangen`).
- Writes are atomic: write `.X.vsieve.tmp` in the same folder, then `os.replace`. Never leave a partial `.vsieve.json`.
- A transcript is **stale** when `source.size` ≠ the current mp3 size. Stale files are re-transcribed.
- Also write `X.srt`, one cue per sentence.
- The queue runs oldest-first by mp3 modification time, and survives restarts (state lives entirely on disk).
- Windows 11, NVIDIA RTX 5060 Ti (Blackwell). There's no Python on the machine yet, and uv provides it.

## Review Focus

1. **Whisper output without punctuation for long stretches** (music, fast speech). Expect sentences to be force-split at the largest pause once they exceed 30 s, never to produce a 5-minute "sentence". Test in Task 3.
2. **Words that are only punctuation or have a leading space** (`" Ich"`, `"…"`, `"«"`). Expect them stripped and attached, never an empty `w`, and never a crash in the lemmatizer alignment. Tests in Tasks 3 and 4.
3. **A file that fails mid-way** (corrupt mp3, CUDA out of memory). Expect it logged and skipped, the watch loop to continue, and no `.vsieve.json` written. Test in Task 6.
4. **Filenames with umlauts, spaces or brackets** (`Kapitel 3 – Über [Teil 1].mp3`). Expect the output names to match exactly and the JSON `source.file` to be the plain filename. Test in Task 5.
5. **An mp3 still being synced by Syncthing.** It's either still a `.syncthing.*.tmp` file or its size is still changing. Expect it to be skipped until it has been unchanged for 2 consecutive scans, and Syncthing temp files never to be picked up. Test in Task 5.

---

### Task 1: Project skeleton and transcript model

**Files:**
- Create: `transcriber/pyproject.toml`, `transcriber/src/vsieve_transcriber/__init__.py`, `transcriber/src/vsieve_transcriber/model.py`, `transcriber/tests/test_model.py`, `.gitignore`

**Interfaces:**
- Produces:
  - `@dataclass Word(w: str, start: float, end: float, lemma: str | None = None)`
  - `@dataclass Segment(start: float, end: float, text: str, words: list[Word])`
  - `@dataclass Transcript(source_file: str, source_size: int, duration: float, language: str, model: str, segments: list[Segment])`
  - `Transcript.to_json() -> str`
  - `Transcript.from_json(s: str) -> Transcript`
  - `FORMAT_VERSION = 1`

- [ ] **Step 1: Set up tooling and the repo**

Run `winget install --id astral-sh.uv -e`, then in a new shell run `uv --version`. Expected: a version is printed.

Run `git init` in the project root.

Create `.gitignore` containing: `.venv/`, `__pycache__/`, `*.pyc`, `.pytest_cache/`, `/android/build/`, `*.tmp`.

In `transcriber/`, run `uv init --package --python 3.12 --name vsieve-transcriber .` and then `uv add --dev pytest`.

Commit the spec, the plan and the skeleton:
```bash
git add .gitignore docs transcriber
git commit -m "chore: project skeleton, design spec and plan 1"
```

- [ ] **Step 2: Write the failing tests** in `transcriber/tests/test_model.py`
```python
def test_round_trip_preserves_everything():
    t = Transcript("Kapitel 1.mp3", 1234, 61.257, "de", "large-v3",
                   [Segment(1.234, 2.5, "Ich bin.", [Word("Ich", 1.234, 1.5, "ich"), Word("bin.", 1.5, 2.5, None)])])
    assert Transcript.from_json(t.to_json()).segments[0].words[0].lemma == "ich"

def test_json_shape_matches_spec():
    d = json.loads(t.to_json())  # same t as above
    assert d["version"] == 1
    assert d["source"] == {"file": "Kapitel 1.mp3", "size": 1234, "duration": 61.26}
    assert d["segments"][0]["start"] == 1.23
    assert d["segments"][0]["words"][0] == {"w": "Ich", "start": 1.23, "end": 1.5, "lemma": "ich"}
    assert "lemma" not in d["segments"][0]["words"][1]   # omitted when None

def test_from_json_rejects_unknown_version():
    with pytest.raises(ValueError): Transcript.from_json('{"version": 2}')
```

- [ ] **Step 3: Run** `uv run pytest tests/test_model.py -v`. Expected: FAIL (an import error).
- [ ] **Step 4: Implement `model.py`.** Use `ensure_ascii=False` and round times to 2 decimals in `to_json`.
- [ ] **Step 5: Run the tests.** Expected: 3 passed.
- [ ] **Step 6: Commit** with `git commit -m "feat(transcriber): transcript v1 model and JSON format"`

---

### Task 2: Atomic writer and SRT export

**Files:**
- Create: `transcriber/src/vsieve_transcriber/output.py`, `transcriber/tests/test_output.py`

**Interfaces:**
- Consumes: `Transcript`, `Segment` (Task 1)
- Produces:
  - `transcript_path(mp3: Path) -> Path` → `X.vsieve.json`
  - `srt_path(mp3: Path) -> Path` → `X.srt`
  - `write_atomic(path: Path, text: str) -> None`
  - `to_srt(t: Transcript) -> str`
  - `write_outputs(mp3: Path, t: Transcript) -> None`, which writes the SRT first, then the JSON last (the JSON's presence means "done")

- [ ] **Step 1: Write the failing tests**
```python
def test_paths(tmp_path):
    mp3 = tmp_path / "Kapitel 3 – Über [Teil 1].mp3"
    assert transcript_path(mp3).name == "Kapitel 3 – Über [Teil 1].vsieve.json"
    assert srt_path(mp3).name == "Kapitel 3 – Über [Teil 1].srt"

def test_write_atomic_leaves_no_temp(tmp_path):
    p = tmp_path / "a.vsieve.json"; write_atomic(p, "ü")
    assert p.read_text(encoding="utf-8") == "ü"
    assert list(tmp_path.iterdir()) == [p]

def test_write_atomic_failure_leaves_no_target(tmp_path, monkeypatch):
    monkeypatch.setattr(os, "replace", lambda *a: (_ for _ in ()).throw(OSError("boom")))
    with pytest.raises(OSError): write_atomic(tmp_path / "a.vsieve.json", "x")
    assert list(tmp_path.iterdir()) == []      # temp cleaned up as well

def test_srt_one_cue_per_sentence():
    # transcript with segments (1.0–2.5 "Ich bin.") and (3661.2–3662.0 "Gut.")
    assert to_srt(t) == "1\n00:00:01,000 --> 00:00:02,500\nIch bin.\n\n2\n01:01:01,200 --> 01:01:02,000\nGut.\n"
```

- [ ] **Step 2: Run** `uv run pytest tests/test_output.py -v`. Expected: FAIL.
- [ ] **Step 3: Implement `output.py`.** The temp name is `"." + mp3.stem + ".vsieve.tmp"` in the same directory, with `os.replace` and cleanup in `finally` on failure.
- [ ] **Step 4: Run the tests.** Expected: 4 passed.
- [ ] **Step 5: Commit** with `git commit -m "feat(transcriber): atomic writer and SRT export"`

---

### Task 3: Sentence splitter

**Files:**
- Create: `transcriber/src/vsieve_transcriber/sentences.py`, `transcriber/tests/test_sentences.py`

**Interfaces:**
- Consumes: `Word`, `Segment` (Task 1)
- Produces:
  - `split_sentences(words: list[Word], max_len: float = 30.0) -> list[Segment]`
  - `ABBREVIATIONS: frozenset[str]` (lowercase, without the trailing dot)

**Rules** (the algorithm the tests don't fully determine):
1. Normalise each word: strip whitespace. A word that is only punctuation (`…`, `«`, `"`, `–`) is glued onto the previous word, or onto the next word if it's first. Its timing extends the word it joins.
2. A word **ends a sentence** if its text, after removing trailing closing quotes and brackets (`"”“»«’')]`), ends in `.`, `!`, `?` or `…`, unless one of these is true:
   - its letters before the final `.` are in `ABBREVIATIONS`, case-insensitive
   - it's a single letter plus `.` (as in `z.` `B.` split by Whisper)
   - it's digits plus `.` (an ordinal)
   - the next word starts with a lowercase letter
   - The last word always ends a sentence.
3. `ABBREVIATIONS` includes at least: `z.b, d.h, u.a, usw, bzw, dr, prof, nr, ca, etc, vgl, s, str, evtl, ggf, inkl, z.t, u.ä, o.ä, bspw, sog, jh, mio, mrd, hr, fr`.
4. **Force split:** if a sentence lasts longer than `max_len`, split it at the largest gap between consecutive words, and repeat until every piece is ≤ `max_len`.
5. `Segment.text` is the words joined with single spaces. `start` is the first word's start and `end` is the last word's end.

- [ ] **Step 1: Write the failing tests.** `w(text, s, e)` is a helper that builds a `Word`.
```python
def test_basic_split():
    segs = split_sentences([w("Ich",0,1), w("bin.",1,2), w("Du",2,3), w("auch!",3,4)])
    assert [s.text for s in segs] == ["Ich bin.", "Du auch!"]
    assert (segs[1].start, segs[1].end) == (2, 4)

def test_abbreviations_and_ordinals_do_not_split():
    words = [w(x, i, i+1) for i, x in enumerate("Das war z. B. am 3. Mai bei Dr. Müller usw. So.".split())]
    assert [s.text for s in split_sentences(words)] == ["Das war z. B. am 3. Mai bei Dr. Müller usw.", "So."]

def test_lowercase_next_word_does_not_split():
    assert len(split_sentences([w("Er",0,1), w("sagte...",1,2), w("und",2,3), w("ging.",3,4)])) == 1

def test_closing_quote_after_period_splits():
    assert len(split_sentences([w("»Ja.«",0,1), w("Dann",1,2), w("nein.",2,3)])) == 2

def test_punctuation_only_and_leading_space_tokens_are_merged():
    segs = split_sentences([w(" Ich",0,1), w(" bin",1,2), w("…",2,2.1), w(" weg.",2.1,3)])
    assert [x.w for x in segs[0].words] == ["Ich", "bin…", "weg."]
    assert segs[0].words[1].end == 2.1

def test_force_split_long_unpunctuated_run():
    # 100 words with no punctuation; a 2 s pause before w40 (about 52 s in total)
    words = [w(f"w{i}", i*0.5 + (2.0 if i >= 40 else 0), i*0.5 + 0.4 + (2.0 if i >= 40 else 0)) for i in range(100)]
    segs = split_sentences(words, max_len=30.0)
    assert all(s.end - s.start <= 30.0 for s in segs)
    assert segs[1].words[0].w == "w40"

def test_empty_input():
    assert split_sentences([]) == []
```

- [ ] **Step 2: Run** `uv run pytest tests/test_sentences.py -v`. Expected: FAIL.
- [ ] **Step 3: Implement `sentences.py`** following the rules above.
- [ ] **Step 4: Run the tests.** Expected: 7 passed.
- [ ] **Step 5: Commit** with `git commit -m "feat(transcriber): sentence splitter with German abbreviation rules"`

---

### Task 4: Lemmatizer with separable-verb joining

**Files:**
- Create: `transcriber/src/vsieve_transcriber/lemmas.py`, `transcriber/tests/test_lemmas.py`

**Interfaces:**
- Consumes: `Segment`, `Word` (Task 1)
- Produces:
  - `@dataclass TokenInfo(lemma: str, dep: str, head: int)`
  - `join_separable(tokens: list[TokenInfo]) -> list[str]`, a pure function
  - `class Lemmatizer(Protocol): def annotate(self, segments: list[Segment]) -> None`, which sets `Word.lemma` in place
  - `class SpacyLemmatizer(Lemmatizer)`, with `__init__(self, model: str = "de_core_news_lg")`
  - `clean_token(w: str) -> str`, which strips surrounding punctuation and returns the original if the result would be empty

- [ ] **Step 1: Add dependencies.** Run `uv add spacy`, then `uv run python -m spacy download de_core_news_lg` and `uv run python -m spacy download de_core_news_sm` (the small model is for tests).
- [ ] **Step 2: Write the failing tests**
```python
def test_join_separable_gives_both_tokens_full_lemma():
    # "Er fängt heute an"  — an (svp) → head fängt (index 1)
    toks = [TokenInfo("er","sb",1), TokenInfo("fangen","ROOT",1), TokenInfo("heute","mo",1), TokenInfo("an","svp",1)]
    assert join_separable(toks) == ["er", "anfangen", "heute", "anfangen"]

def test_join_separable_without_particle_is_identity():
    assert join_separable([TokenInfo("ich","sb",1), TokenInfo("sein","ROOT",1)]) == ["ich", "sein"]

def test_clean_token():
    assert clean_token("»Hallo!«") == "Hallo"
    assert clean_token("…") == "…"

@pytest.mark.slow
def test_spacy_end_to_end_small_model():
    seg = Segment(0, 3, "Er fängt heute an.", [Word("Er",0,1), Word("fängt",1,2), Word("heute",2,2.5), Word("an.",2.5,3)])
    SpacyLemmatizer("de_core_news_sm").annotate([seg])
    assert seg.words[1].lemma == "anfangen" and seg.words[3].lemma == "anfangen"
    assert seg.words[0].lemma.lower() == "er"
```
Register the `slow` marker in `pyproject.toml` (`[tool.pytest.ini_options] markers = ["slow: needs spaCy models"]`).

- [ ] **Step 3: Run** `uv run pytest tests/test_lemmas.py -v`. Expected: FAIL.
- [ ] **Step 4: Implement `lemmas.py`.** `SpacyLemmatizer.annotate` builds `spacy.tokens.Doc(nlp.vocab, words=[clean_token(w.w) for w in seg.words])` and runs `nlp(doc)`. That gives one token per Word, so alignment is 1:1. It then maps the tokens to `TokenInfo(t.lemma_, t.dep_, t.head.i)` and passes them to `join_separable`. The particle is prefixed to the head's lemma (`an` + `fangen`).
- [ ] **Step 5: Run** `uv run pytest tests/test_lemmas.py -v`. Expected: 4 passed.
- [ ] **Step 6: Commit** with `git commit -m "feat(transcriber): spaCy lemmatizer with separable verb joining"`

---

### Task 5: Queue scanner (pending, stale and still-syncing files)

**Files:**
- Create: `transcriber/src/vsieve_transcriber/queue.py`, `transcriber/tests/test_queue.py`

**Interfaces:**
- Consumes: `transcript_path` (Task 2), `Transcript.from_json` (Task 1)
- Produces:
  - `class Scanner`, with `__init__(self, roots: list[Path])`
  - `Scanner.scan() -> list[Path]`, which returns mp3s that are pending or stale **and** stable, oldest mtime first

**Rules:**
- Recurse through every root. Only take `*.mp3` (case-insensitive), skipping names starting with `.syncthing.` or `~syncthing~`, and anything ending in `.tmp`.
- **Pending:** there's no transcript next to the file. **Stale:** the transcript exists but `source.size` ≠ the file's size, or the JSON can't be parsed or has the wrong version.
- **Stable:** the file had the same size and mtime in the previous `scan()` call, so a file needs to have been seen twice. State is kept in memory, and after a restart a file just needs one more scan.

- [ ] **Step 1: Write the failing tests**
```python
def test_new_file_needs_two_scans(tmp_path):
    mp3 = tmp_path / "Buch" / "Kapitel 3 – Über [Teil 1].mp3"; mp3.parent.mkdir(); mp3.write_bytes(b"x"*10)
    s = Scanner([tmp_path]); assert s.scan() == []; assert s.scan() == [mp3]

def test_growing_file_is_not_stable(tmp_path):
    mp3 = tmp_path / "a.mp3"; mp3.write_bytes(b"x"); s = Scanner([tmp_path]); s.scan()
    mp3.write_bytes(b"xx"); assert s.scan() == []

def test_done_file_skipped_and_stale_file_returned(tmp_path):
    done, stale = tmp_path / "done.mp3", tmp_path / "stale.mp3"
    for p in (done, stale): p.write_bytes(b"x"*10)
    write_outputs(done, transcript_for(done, size=10)); write_outputs(stale, transcript_for(stale, size=99))
    s = Scanner([tmp_path]); s.scan(); assert s.scan() == [stale]

def test_corrupt_json_counts_as_stale(tmp_path): ...    # transcript_path(mp3).write_text("{")  → mp3 returned

def test_syncthing_temp_files_ignored(tmp_path):
    (tmp_path / ".syncthing.a.mp3.tmp").write_bytes(b"x"); (tmp_path / "~syncthing~b.mp3.tmp").write_bytes(b"x")
    s = Scanner([tmp_path]); s.scan(); assert s.scan() == []

def test_oldest_first(tmp_path): ...   # two files with os.utime mtimes 100 and 200 → [older, newer]
```
`transcript_for(mp3, size)` is a test helper that builds a one-segment `Transcript` with `source_file=mp3.name`.

- [ ] **Step 2: Run** `uv run pytest tests/test_queue.py -v`. Expected: FAIL.
- [ ] **Step 3: Implement `queue.py`.**
- [ ] **Step 4: Run the tests.** Expected: 6 passed.
- [ ] **Step 5: Commit** with `git commit -m "feat(transcriber): queue scanner with stale and still-syncing detection"`

---

### Task 6: ASR adapter, pipeline and error isolation

**Files:**
- Create: `transcriber/src/vsieve_transcriber/asr.py`, `transcriber/src/vsieve_transcriber/pipeline.py`, `transcriber/tests/test_pipeline.py`

**Interfaces:**
- Consumes: `split_sentences` (Task 3), `Lemmatizer` (Task 4), `write_outputs` (Task 2), `Transcript`/`Word` (Task 1)
- Produces:
  - `class Asr(Protocol)`, with `def transcribe(self, mp3: Path, language: str) -> tuple[list[Word], float]` returning the words and the duration
  - `class WhisperAsr(Asr)`, with `__init__(self, model: str = "large-v3", device: str = "cuda", compute_type: str = "float16")`
  - `process_file(mp3: Path, asr: Asr, lemmatizer: Lemmatizer, model_name: str, language: str) -> Transcript`, which writes the outputs and returns the transcript
  - `process_queue(files: list[Path], asr, lemmatizer, model_name, language, log: logging.Logger) -> tuple[int, int]` returning `(ok, failed)`. It catches **any** exception per file, logs it with the filename, and continues.

- [ ] **Step 1: Add the dependency.** Run `uv add faster-whisper`.
- [ ] **Step 2: Write the failing tests** using `FakeAsr`, which returns a fixed word list, and `FakeLemmatizer`, which sets `lemma = w.lower()`:
```python
def test_process_file_writes_sentence_segmented_lemmatized_json(tmp_path):
    mp3 = tmp_path / "k.mp3"; mp3.write_bytes(b"x"*7)
    t = process_file(mp3, FakeAsr([w("Ich",0,1), w("bin.",1,2), w("Gut.",2,3)], 3.0), FakeLemmatizer(), "large-v3", "de")
    d = json.loads(transcript_path(mp3).read_text(encoding="utf-8"))
    assert d["source"] == {"file": "k.mp3", "size": 7, "duration": 3.0}
    assert [s["text"] for s in d["segments"]] == ["Ich bin.", "Gut."]
    assert d["segments"][0]["words"][0]["lemma"] == "ich"
    assert srt_path(mp3).exists()

def test_failure_is_isolated_and_writes_nothing(tmp_path, caplog):
    bad, good = tmp_path / "bad.mp3", tmp_path / "good.mp3"
    for p in (bad, good): p.write_bytes(b"x")
    asr = FakeAsr(..., raise_for={"bad.mp3": RuntimeError("CUDA out of memory")})
    assert process_queue([bad, good], asr, FakeLemmatizer(), "large-v3", "de", logging.getLogger("t")) == (1, 1)
    assert not transcript_path(bad).exists() and transcript_path(good).exists()
    assert "bad.mp3" in caplog.text and "CUDA out of memory" in caplog.text
```

- [ ] **Step 3: Run** `uv run pytest tests/test_pipeline.py -v`. Expected: FAIL.
- [ ] **Step 4: Implement `pipeline.py` and `asr.py`.** `WhisperAsr` uses `WhisperModel(model, device=device, compute_type=compute_type)` and calls `transcribe(str(mp3), language=language, word_timestamps=True, vad_filter=True, condition_on_previous_text=False)`. It flattens `segment.words` into `Word(w=word.word, start=word.start, end=word.end)` and returns `info.duration`. The model is loaded once, in `__init__`.
- [ ] **Step 5: Run the tests.** Expected: 2 passed.
- [ ] **Step 6: Commit** with `git commit -m "feat(transcriber): whisper adapter and per-file error-isolated pipeline"`

---

### Task 7: CLI, the GPU check on the real machine, and Windows autostart

**Files:**
- Create: `transcriber/src/vsieve_transcriber/cli.py`, `transcriber/tests/test_cli.py`, `transcriber/README.md`
- Modify: `transcriber/pyproject.toml` (add the script entry `vsieve-transcribe = "vsieve_transcriber.cli:main"`)

**Interfaces:**
- Consumes: `Scanner` (Task 5), `process_queue`, `WhisperAsr` (Task 6), `SpacyLemmatizer` (Task 4)
- Produces: the CLI.
  - `vsieve-transcribe once <folder>... [--model large-v3] [--language de] [--device cuda] [--compute-type float16] [--spacy-model de_core_news_lg]`
  - `vsieve-transcribe watch <folder>... [same options] [--interval 60]`
  - `main(argv: list[str] | None = None, asr_factory=WhisperAsr, lemmatizer_factory=SpacyLemmatizer) -> int`
- Behaviour:
  - `once` scans twice, 2 s apart, so stable files qualify, processes everything and exits `0`, or `1` if any file failed.
  - `watch` loops `scan → process_queue → sleep(interval)` until Ctrl+C. It loads the models lazily, only when the first file is pending, and logs to stdout and to `%LOCALAPPDATA%\vsieve-transcriber\transcriber.log`.
  - When any root has a `.stignore` that doesn't contain `.*.vsieve.tmp`, it prints a warning line with the exact line to add.

- [ ] **Step 1: Write the failing tests** with fake factories:
```python
def test_once_processes_and_returns_zero(tmp_path): ...   # one mp3 → exit 0, json exists
def test_once_returns_one_on_failure(tmp_path): ...       # FakeAsr raises → exit 1
def test_warns_about_missing_stignore_pattern(tmp_path, capsys):
    (tmp_path / ".stignore").write_text("*.part\n"); main(["once", str(tmp_path)], FakeAsrFactory, FakeLemFactory)
    assert ".*.vsieve.tmp" in capsys.readouterr().out
```
- [ ] **Step 2: Run** `uv run pytest tests/test_cli.py -v`. Expected: FAIL.
- [ ] **Step 3: Implement `cli.py`** with argparse, and add the script entry.
- [ ] **Step 4: Run the full suite** with `uv run pytest -v`. Expected: all tests pass, including the `slow` ones.
- [ ] **Step 5: Check the GPU on the real machine (RTX 5060 Ti).** Run:
  `uv run python -c "import ctranslate2; print(ctranslate2.__version__, ctranslate2.get_cuda_device_count())"`
  Expected: the device count is `1`.
  - **If it's 0, or loading fails:** install the CUDA 12 runtime libraries with `uv add nvidia-cublas-cu12 "nvidia-cudnn-cu12>=9"`, put their `bin` folders on `PATH` from `cli.py` at startup (`os.add_dll_directory` for each `site-packages/nvidia/*/bin`), and re-run.
  - **If Blackwell still isn't supported** by the installed CTranslate2, upgrade to the newest ctranslate2. As a last resort, fall back to `--device cpu --compute-type int8 --model medium`, and report this to the user rather than hiding it.
- [ ] **Step 6: Test on real audio.** Copy one real German mp3 chapter into `%TEMP%\vs-test\` and run `uv run vsieve-transcribe once %TEMP%\vs-test`. Expected:
  - Exit code `0`, with `.vsieve.json` and `.srt` next to the mp3.
  - Opening the JSON shows sentences that end at real sentence ends, and lemmas present.
  - At least one separable verb, if the text has one, carries the joined lemma.
  - Record the processing time against the audio length in the README.
- [ ] **Step 7: Write `README.md`.** It covers:
  - install (uv and the spaCy model)
  - the `.stignore` line `.*.vsieve.tmp`
  - the commands
  - autostart via Task Scheduler: `schtasks /Create /TN "VocabSieve Transcriber" /SC ONLOGON /TR "\"<path>\uv.exe\" run --project <path>\transcriber vsieve-transcribe watch \"<Syncthing audio folder>\"" /RL LIMITED`
  - the GPU troubleshooting notes from Step 5
- [ ] **Step 8: Commit** with `git commit -m "feat(transcriber): CLI with once/watch modes, README and autostart"`
