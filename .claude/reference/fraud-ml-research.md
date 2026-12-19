# Research: a machine-learning fraud module (not decided)

Written by Claude on 2026-12-19 at José's request, so that a new session has this research without redoing it. It is **not** a design and **not** a decision:
- The module is undecided. Adding it reverses "Out of scope: machine learning" in `CLAUDE.md` (Scope), so José decides first.
- If he adds it, he designs it himself (`collaboration.md`). Use this file to check his design and to point him to sources, not to hand it over.
- "Checked" means verified on 2026-12-19 against the source named. "Inference" and "opinion" mean exactly that. Check again anything a provider or a regulator may have changed since.

## Recommended shape (Claude's opinion)

- **When:** after milestone 6, and after milestone 7's fraud rules, whose counters become the model's inputs.
- **Scoring:** logistic regression, σ(w·x + b), in plain Java in the fraud area. It is a dot product with no network call, so there is no "fraud service is down" failure.
- **Training:** offline, in Python with NumPy, gradient descent written by hand. For the mean log-loss the gradient is Xᵀ(σ(Xw) − y) / n. The log-loss is convex, so every local minimum is a global one. With L2 regularization it is strictly convex and has exactly one minimum; without it, data that a line separates perfectly has none (the weights grow forever). scikit-learn's `LogisticRegression` only to check the result.
- **No PyTorch.** Its automatic gradients would do the part the maths plan has José derive by hand. A neural network would be the reason to use it: a separate decision after logistic regression works, and Java would then need its own matrix code or a runtime such as ONNX Runtime (a dependency).
- **Inputs:** the amount against the merchant's usual amounts, card country against IP country, payments per card in a sliding window, a card never seen before (the vault's HMAC fingerprint).
- **Imbalance:** if training keeps only a fraction β of the good payments, correct the model's odds: true odds = β × sample odds. Checked numerically: β = 0.1 and a true p of 0.002 give a sample p of about 0.0196, which corrects back to 0.002.
- **Decision:** by expected cost: block, ask for 3D Secure, or ask for PSD2's TRA exemption (below). Exempting the lowest-risk payments first until the fraud-rate budget is used is a knapsack-style choice (topic 3).
- **Rollout:** shadow mode first: score every payment, log the score and its inputs, decide nothing, compare with the rules.
- **Evaluation:** precision and recall, trained on earlier weeks and tested on later ones, because fraud labels (chargebacks) arrive weeks later. With 98 frauds in the test set (a fifth of Kaggle's 492) and a recall near 0.8, a 95% interval for recall is about ±0.08 (checked: standard error 0.0404; at a recall of 0.5 it widens to about ±0.10). MCS 19.4 and 19.5 cover this.
- **Reasons for merchants:** the inputs that added most to a score (each wᵢxᵢ).
- **Who writes what:** José writes the inputs, the scorer and the decision (the fraud area is core code), the training and the evaluation. Claude may write the fake traffic and the plumbing (exporting logged inputs, loading the weights file) if he asks.

## Setup, only when the module starts

None before (José asked on 2026-12-19). Nothing planned before the module needs Python: the maths exercises run in jshell, which comes with JDK 25. When it starts: one top-level folder (for example `fraud-model/`) beside `backend/` and `frontend/`; a pinned Python version; NumPy, scikit-learn, Jupyter and matplotlib; a local virtual environment that git ignores; the tool (uv, or venv with pip) chosen then. It is a new dependency, so ask first (`collaboration.md`). The gateway reads only a small file of trained numbers, so the Java build and the Docker images get nothing new.

## Data

- The project's rule: no data from an employer or a real payment provider (`payments-domain.md`).
- Fake traffic: the "Fraud Detection Handbook" (Le Borgne, Siblini, Lebichot, Bontempi; Université Libre de Bruxelles, 2022) has a transaction simulator with fraud scenarios that change over time and labels that arrive about a week late.
- Kaggle's "Credit Card Fraud Detection" dataset (checked): 284,807 transactions over two days of September 2013, 492 frauds (0.172%); columns V1 to V28 are PCA outputs. It comes from Worldline, a payment provider, with ULB, so it breaks the rule above unless José amends it for offline study. Its licence is not verified (pages differ: DbCL or CC0). Useful offline to practise the training maths. It can't test the gateway's scorer: a payment can't produce the PCA columns, and there are no ids.

## How providers do it (checked, public pages)

- Adyen: its model predicts the probability that a payment ends in a fraudulent chargeback. Its risk rules add up scores, and a total of 100 or more blocks the payment. It shows the most influential signals behind each score.
- Stripe: cardholders typically have 120 days to dispute. Its fraud primer (Spanish edition, updated 2021) defines precision and recall, says each business balances fraud against blocked good customers according to its margins, and lists example inputs (an IP seen before, card country against IP country, the number of countries in 24 hours, device time against UTC). It calls linear regression, decision trees and random forests enough for most industrial uses. Radar retrains daily (Stripe's 2018 Radar 2.0 post).

## PSD2's transaction risk analysis (TRA) exemption (checked)

- Commission Delegated Regulation (EU) 2018/389, Articles 18 and 19 and the Annex. A remote card payment may skip strong customer authentication if the provider's fraud rate is at most 0.13% (payments up to €100), 0.06% (up to €250) or 0.01% (up to €500).
- The fraud rate is the value of fraud divided by the value of all remote card transactions, authenticated or exempted, over a rolling 90 days. The EBA says it is calculated per transaction type, not per amount band.
- Adyen and Stripe both request TRA based on their own risk analysis. Stripe offers it up to €250 for EEA merchants (inference: its fraud rate is at most 0.06%).
- With an exemption, the liability shift doesn't apply.
- Redsys: exemptions (`DS_MERCHANT_EXCEP_SCA`) must be activated by the bank (Open decisions in `CLAUDE.md`).
- PSD3 and the Payment Services Regulation will replace these rules; their dates are not verified.

## The maths in it

Topics 7 and 8 of José's list, plus convex optimization from topic 3 ("Maths through the gateway" in `CLAUDE.md`): vectors, dot products and matrix–vector products; logistic regression; maximum likelihood and the log-loss; gradient descent and convexity; L2 regularization; Bayes (base rates and the undersampling correction); expected cost; precision, recall and confidence intervals.
