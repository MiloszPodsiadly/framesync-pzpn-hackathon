# FrameSync contributor instructions

- Follow `prompts/FrameSync_FS-001_Kickoff_Prompt_Pack.md` in ascending prompt order. Complete and report each stage before moving to the next; stop on a critical failure.
- Preserve existing user files and local changes. Keep work on `FS-001-competition-planning-workspace`.
- Do not push, merge, reset, or perform destructive cleanup. Keep changes uncommitted during implementation. Before any commit, show the completed diff and ask the user for explicit approval.
- Keep the architecture boundaries in `docs/architecture.md`: domain has no framework or persistence dependencies; scheduling engine has no Spring or JDBC; HTTP DTOs stay outside the domain; validation is independent of the solver model.
- Do not claim a check passed unless it was run. Report PASS, FAIL, BLOCKED, or NOT RUN with the actual command and reason.
- Keep the product scope in `docs/branch-scope.md`; do not present demo data as real league data or claim PZPN integration/compliance.
