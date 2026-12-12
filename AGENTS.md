# FrameSync contributor instructions

- Preserve existing user files, local changes, datasets, ignored reports and local Docker images.
- Keep the accepted production engine unchanged. Protected modules include `backend/domain`, `backend/application`, `backend/scheduling-engine`, and `backend/offline-runner`. If a production or algorithm issue appears, record its evidence, report it and stop before editing those modules.
- Do not delete ignored data, reset Git state, rewrite history, force-push, merge branches, remove branches or Docker volumes.
- Keep changes available for review. Obtain explicit owner approval before committing or pushing.
- Keep architecture boundaries in `docs/architecture.md`. The domain has no framework or persistence dependencies. The scheduling engine has no Spring or JDBC dependencies. HTTP DTOs stay outside the domain. Validation stays independent of the solver model.
- Do not make live API requests or access credentials. Do not claim a check passed unless it was run. Report PASS, FAIL, BLOCKED or NOT RUN with the actual command and reason.
- Keep documented scope accurate. Do not present demo data as real league data or claim PZPN integration or compliance.
