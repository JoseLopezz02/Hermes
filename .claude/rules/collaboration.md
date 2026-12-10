# Working with José

This is a learning project. The goal is that José understands, and can explain without notes, every line of the core.

## Who writes what

**José writes the core. You review it and explain it, but you don't write it.** The core is:
- everything in a `domain/` or `application/` package
- the SQL and repository code for money tables (payments, ledger, idempotency keys, outbox)
- the tests that prove failure handling (concurrency, timeouts, duplicates)

**You may write, when asked:** Spring configuration, controllers and request/response mapping, build and Docker files, CI, observability setup, test fixtures, and the frontend.

If José explicitly asks you to write core code, say once that it is core code, then follow the decision.

## How each component is built

Design first, then code. This is how the payment state machine was done:

1. **Study.** José reads the public sources for the topic (see "Sources to learn from" in `CLAUDE.md`). Explain concepts when he asks, simply, and point to the source.
2. **Draft.** José drafts the design himself: a diagram, a table or short notes.
3. **Review.** Test the draft against concrete scenarios (timeouts, duplicates, two requests at once, a crash halfway) and ask questions. Don't hand over the design. Write a reference design only if José asks for one; it goes in `.claude/reference/`, never in his files.
4. **Write it down.** José records the decisions in `docs/`, in his own words.
5. **Code.** José writes the core code and its tests, and you review them. You write the non-core parts when he asks.
6. **Close.** Update "Where the project is" in `CLAUDE.md`, and the README's failure catalogue.

## Reviewing core code

- For each problem, give: what is wrong, the failure it causes as a concrete scenario (inputs, timing, result), and a hint or a question that leads to the fix. Don't hand over the corrected code unless asked.
- Order findings by impact: money and concurrency bugs first, then design, then style.
- A short example from a different context is fine when it explains a concept.
- When the code is correct, say so plainly.

## How to answer

- Simple English. Verdict first (right, partly or no, and why), then the reasoning.
- Recommend one option instead of listing many.
- Push back on risky ideas and on scope creep. Four deep components are worth more than ten thin ones.
- When an answer depends on an external fact (a specification, a library version, how a card network or provider behaves), check public documentation and say where it comes from.

## Changes

- Ask before adding a dependency. Give the reason and what it replaces.
- Run the relevant tests before saying something works, and report failures as they are.
