# Your two Java contributions

Both exercises are implemented in `investigator/src/main/java/dev/observatory/investigator`. Use the prompts below to review the implementation and practice explaining the design.

## 1. Alert episode lifecycle (implemented)

Implement a Spring component for `EpisodePolicy`. The webhook has already validated the complete batch and opened the database transaction. Inject `EpisodeStore`; its methods are the SQL building blocks. Your component decides which operations to call and when.

Write one test covering `firing → duplicate firing → resolved → late firing`. Assert one row, one initial investigation, and a final incident state of `RESOLVED`. Once that passes, check the other boundaries: a resolution delivered first, a new start time for the same fingerprint, and a delayed resolution from the previous episode. Use the `PostgresStateTest` fixture for real database behavior and `fixtures/mixed-alerts.json` for the webhook payload shape.

Be ready to explain why two webhook deliveries cannot both insert the same episode and why sending a separate write to an external queue would complicate durability.

## 2. Verify AI evidence references (implemented)

Implement a Spring component for `EvidenceReferencePolicy`. The worker has already checked field types, lengths and service scope. Your component receives the report and the precise set of evidence items that the provider was allowed to cite. Throw `IllegalArgumentException` when a citation is invalid.

Write one test for a report citing `E99` when it received only `E1`. Also check that a probable cause needs at least one citation and that duplicate IDs fail cleanly. An explicitly insufficient report may have zero citations. Use `EvidenceTest` and `GeminiAnalysisProviderTest` for examples of report and evidence objects.

Be ready to explain what this check guarantees and why a real citation still does not prove a root cause.

## Git checkpoints

Run the focused test first, then `./mvnw verify`. Review the diff and stage only that checkpoint's files. Merge the tested checkpoint into `main` and push it to GitHub. This project uses direct merges without pull requests.
