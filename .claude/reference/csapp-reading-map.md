# Reading map: "Computer Systems: A Programmer's Perspective" (CS:APP)

Written by Claude on 2026-12-21 at José's request: which sections to read, and at which step of the gateway. When a step starts, read its stop below **before** the code, together with that step's Maths line in `CLAUDE.md`.

- **Edition:** third, by Bryant and O'Hallaron. Sections and pages were checked against the authors' contents (csapp.cs.cmu.edu/3e/pieces/preface3e.pdf). What a section says was not checked: there is no copy of the book here.
- **"Global Edition" on the cover?** Read the text, but not its practice or homework problems: the authors say another person wrote those and that they "have many errors" (csapp.cs.cmu.edu/3e/errata.html).
- **What the book is for:** how the machine, the threads and the network behave. It isn't a maths or a machine-learning book; the last two sections say what it leaves out.
- **Size:** about 130 pages for stops 1 to 8. Machine learning adds about 30, plus about 45 optional.
- The questions have no answers here on purpose. Work them on paper, then ask Claude to check them.

## The map

| Stop | When | Read | Pages |
|---|---|---|---|
| 1 | Step 3: state machine | 12.4 to 12.5.3, 12.7.1, 12.7.4 | 992–1004, 1020–1023, 1025–1027 |
| 2 | Step 4: money, Luhn, vault | 2.1.6, 2.1.7, 2.2.3, 2.2.7, 2.3.1 to 2.3.5, 2.4.1 | 50–56, 64–70, 81–83, 84–101, 109–112 |
| 3 | Step 4: threads and queueing | 12.2, 12.3.8, 12.5.4, 12.5.5 | 977–985, 991–992, 1004–1013 |
| 4 | Milestone 3: timeouts, failover | 11.3.3 to 11.4.6, 11.5.1 to 11.5.3 | 929–937, 948–953 |
| 5 | Milestone 3b: RSA, elliptic curves | 2.1.1 to 2.1.4 | 36–49 |
| 6 | Milestone 4: ledger | 12.7.5 | 1027–1030 |
| 7 | Milestone 5: webhooks, outbox | 12.5.4 again | 1004–1008 |
| 8 | Milestone 6: load test | 1.9.1, 5.14, 6.1.3 to 6.3, 9.10.1, 9.10.2 | 22–24, 562–568, 600–614, 865–869 |
| 9 | Machine-learning module (not decided) | 2.4, 6.5 to 6.6.2; optional 5.1, 5.2, 5.7 to 5.9, 12.6 | 108–126, 633–647; 498–504, 517–547, 1013–1020 |

Milestone 7 (fraud rules) has no stop: its maths is Bayes' rule, which this book doesn't cover (MCS chapter 17 does).

## Why each stop, and a question to answer

**1. State machine.** The book's `count++` with two threads has the same shape as two captures of one payment: read, check, write. A progress graph draws every possible order of the steps, so it is a proof and not one lucky test run.
- Question: draw the graph for two captures with `SELECT`, check and `UPDATE` as separate steps, and mark the unsafe region. What happens to that region with `UPDATE ... WHERE status = :expected`?
- In the code: `PaymentOrderRepository.moveStatus`, `PerKeyRateLimiter`, and `AllAtOnce` in the tests.

**2. Money, Luhn and the vault.** A Java `long` is arithmetic modulo 2⁶⁴; Luhn is modulo 10 and RSA modulo n, so this prepares topic 5. XOR (2.1.6, 2.1.7) is how AES-GCM mixes its key stream with the card. 2.4.1 shows why money is never a `double`.
- Questions: with 8 bits, what is 100 + 100, and how can you detect the overflow from the signs alone? If two cards are encrypted with the same key and the same IV, what is ciphertext 1 XOR ciphertext 2?
- To check the first one: -56.

**3. Threads.** The prethreaded server is a small Tomcat: a fixed set of threads that take connections from a bounded buffer. HikariCP's pool behaves like a semaphore that starts at 10. Read 12.2 before deciding on virtual threads: waiting on many connections without one operating-system thread each is the same idea.
- Question: with 200 threads and a bank that takes 5.3 s, which of the book's two semaphores (slots, items) is the one that blocks? Then do the queueing exercise of step 4.

**4. Timeouts and failover.** Connecting and reading are separate steps, and they fail differently.
- Question: for each of these, can the bank have received the payment: connection refused, connect timeout, read timeout, connection closed halfway through the answer? Which ones allow failover to a second acquirer?

**5. Keys and curves.** The maths works on numbers and the code works on bytes, so byte order matters. X25519 and Ed25519 use little-endian (RFC 7748, RFC 8032); Java's `BigInteger` reads bytes as big-endian.
- Question: which number are the bytes `01 00` in each order? To check: 256 and 1.

**6. Ledger.** The deadlock rule for mutexes also works for row locks.
- Question: two transactions each update accounts A and B. Draw the order that deadlocks, then name a rule that makes it impossible.

**7. Outbox.** The payment transaction is the producer, the webhook worker is the consumer, and the table is the buffer.
- Question: what does `FOR UPDATE SKIP LOCKED` replace in the book's solution, and what happens to an item if the consumer crashes after taking it?

**8. Load test.** Amdahl's Law says which part is worth making faster. The memory hierarchy explains why a B-tree reads whole pages. Garbage collection can appear in the p99, and its "reachable" objects are the same graph search as step 3's "can every status reach a final one".
- Question: authorize took about 7.1 s on 2026-12-21, almost all of it at Redsys. If the gateway's own work took zero time, how much faster would it be?

**9. Machine learning.** The book doesn't teach it, but it explains two things the module will meet:
- *Numbers (2.4, the important one).* The sigmoid and the log-loss break with ordinary `double` values. Question: from which whole number x does `1 - 1/(1 + Math.exp(-x))` give exactly 0, and what does the log-loss become then? To check: 37 (run on JDK 25). How can the formula be rewritten to avoid it?
- *Speed (6.5 to 6.6.2, then chapter 5).* Why the order of the loops changes the time of a matrix product, and much of why NumPy is faster than a Python loop. The scorer is one small dot product, so it doesn't need this; the training does.

## Mistakes in the book, in these pages

From the authors' errata page (read 2026-12-21). Correct them in your copy first:

| Page | Correction |
|---|---|
| 82 | The derivation uses B2U, not B2T (third line, and the left side of the first equation) |
| 93 | Figure 2.26: the minus signs were printed as "2" |
| 111 | Problem 2.45, third row: 25/16 |
| 125 | The number is -2147483648 |
| 568 | The predicted speedup is 1/(1-α) = 39.4 |
| 640 | Figure 6.40: line 22 is `i += stride`; line 35 is `sizeof(long)` |
| 997 | Figure 12.17: Uᵢ is `addq $1, %rdx`; Sᵢ is `movq %rdx, cnt(%rip)` |
| 1029 | The deadlock rule is simply: each thread acquires its mutexes in the same order. The release order doesn't matter |

## The nine maths topics

| Topic | In this book |
|---|---|
| 1 Asymptotic analysis | only the reason behind B-trees (6.1.3 to 6.3) |
| 2 Graphs | progress graphs (12.5.1), reachability (9.10.1) |
| 4 Logic | Boolean algebra (2.1.6), the semaphore invariant (12.5.2) |
| 5 Number theory | modular arithmetic of integers (2.3) |
| 7 Linear algebra | only how fast a matrix product runs (6.6.2) |
| 3, 6, 8, 9 (optimization, probability, statistics, Fourier) | nothing |

For the maths itself, keep MCS, DPV, Adan and Resing, and Grinstead and Snell. For transactions and isolation, which the book doesn't cover, use the PostgreSQL 18 docs, chapter 13.

## Not needed for the gateway

Chapters 3, 4, 7, 8 and 10, and the rest of 5, 6 and 9.
