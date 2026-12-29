# KLE — Kenny Language Engine

KLE is an offline, disk-first lexical subsystem embedded in AI Messenger. It has its own
SQLite database and package, separate from the GGUF runtime. Lexical analysis and
incremental learning do not download or require a GGUF model.

## Implemented foundation

- Unicode-aware tokenization and accent/case normalization.
- Basic French/English language hints and conservative intent classification.
- First-pass grammar labels (pronoun, determiner, preposition, verb, content word).
- Conservative lemma mapping for selected irregular verbs and common endings.
- Shared vocabulary plus isolated per-character lexical observations.
- Persistent SQLite storage with indexed lookups; the complete vocabulary is never
  loaded into RAM.
- Frequency learning and bounded adjacent-token co-occurrence relations.
- Learning-event provenance (character, source, timestamp, token count).
- Bounded analysis/retrieval and deterministic greeting/thanks drafts.
- AI Messenger records each incoming message in KLE under the matching character ID.
  Selected lexical signals are added to the GGUF prompt as hints, not verified facts.
- KLE database reads/writes run on Dispatchers.IO; a KLE failure does not block chat.
- No KLE network requests and no automatic deletion of learned entries.

## Important limits

This is a lexical and rule-based language substrate, not a neural language model.
It does not yet understand arbitrary meaning, reason deeply, or generate rich free-form
dialogue by itself. Grammar heuristics are intentionally conservative and currently
cover only a small subset of French and English. The existing GGUF generation remains
the open-ended response generator; KLE enriches its context but does not replace it.

## Character separation

Shared vocabulary uses an empty owner key. Every character's learned vocabulary and
associations use that character's own ID. Retrieval only returns shared entries and
the selected character's private entries. Never pass one character's ID for another.

## Certification gates

1. Run JVM tests for normalization, language hints, intent, and grammar rules.
2. Add Android database tests for per-character isolation, frequency increments,
   association updates, persistence after reopen, and bounded retrieval.
3. Add a reviewed multilingual seed lexicon with source and licence provenance.
4. Expand morphology and syntax with tests, avoiding speculative automatic corrections.
5. Add semantic relations with provenance and confidence; never overwrite source evidence.
6. Verify APK build and real-device performance on the target low-RAM Android phone.

A lexical co-occurrence must never be promoted silently into a verified fact. A phrase
example or repeated word must not be treated as proof of a user's preference or identity.
