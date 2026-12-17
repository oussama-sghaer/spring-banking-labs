# L16 assets

No data files: the 600 transactions are synthetic, generated in `TransactionRepository` from a fixed seed
(accounts ACC-000001..ACC-000005, June-November 2026, invented counterparties).

| Path | What |
|---|---|
| `src/main/java/.../TransactionRepository.java`, `Transaction.java`, `TransactionQuery.java` | Provided: data and the only query the service can run (max 50 rows) |
| `src/main/java/.../SearchController.java`, `SearchResult.java` | Provided: `POST /api/v1/search`, 422 when refused |
| `src/main/java/.../NaturalLanguageSearch.java` | Yours (skeleton with TODOs) |
| `src/main/java/.../EvalRunner.java` | Provided: `./gradlew :L16-spring-ai:eval` scores `eval/search-eval.jsonl`, writes `eval/results.json` |
| `eval/search-eval.jsonl` | 20 cases: 16 searches (2 in French) with the expected filters, 4 write requests to refuse |
| `checks/` | `ScriptedChatModel` (stub LLM, no network), `SearchCheck` (1-6), `EvalCheck` (7) |

The builder proved the checks with a throwaway reference (deleted): 11/12 with the stub model, 12/12 after an
oracle model that knows the expected filters produced `eval/results.json` (20/20); a sabotaged oracle scored 0.9;
a results file with 0.75 fails check 7. No real model was run: choosing and downloading one is Oussama's decision.
