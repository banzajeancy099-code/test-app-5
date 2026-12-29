# KLE — Kenny Language Engine

KLE is an offline, disk-first lexical subsystem inside AI Messenger. It is separate
from the GGUF runtime and does not download or require a GGUF file for lexical analysis.

## Foundation added
- Unicode-aware token normalization.
- Shared vocabulary plus isolated per-character observations.
- Persistent SQLite storage with indexed lookups; the complete vocabulary is never
  loaded into RAM.
- Frequency learning and bounded adjacent-token co-occurrence links.
- Learning-event provenance (character, source, timestamp, token count).
- Bounded analysis and deterministic greeting/thanks response drafts.
- No network calls and no automatic deletion of learned entries.

## Limits
A large dictionary is not a trained neural language model. This first foundation does
not understand arbitrary meaning, perform deep reasoning, or generate rich open-ended
dialogue. It is a lexical and association substrate. The existing GGUF conversation
path is untouched until KLE has tests and an explicit adapter.

## Certification gates
1. Test Unicode, language hints, per-character isolation, frequency updates, database
   reopen, and bounded recall.
2. Add a reviewed multilingual seed lexicon with source and licence provenance.
3. Add morphology and grammar through explicit finite-state rules.
4. Add contradiction-aware semantic memory links without overwriting source evidence.
5. Integrate through an opt-in adapter only after tests pass.
6. Verify APK build and behavior on the target low-RAM phone.

Private character observations must never leak into another character's context.
A lexical co-occurrence must never be silently promoted into a verified fact.
