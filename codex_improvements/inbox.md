# Inbox

- 2026-10-31: Recovered a wrong-checkout commit after ctx_shell ignored its cwd argument: restored AI to 15be055 with a soft reset, preserving user work. Use explicit absolute git -C paths for every checkout operation; preserve existing hooks and use git lfs install --local --skip-repo plus explicit git lfs push when hook installation conflicts.

- 2026-10-30: Git publication blocked: `git switch -c feat/offline-speech-terminal` could not create `.git/refs/heads/feat/offline-speech-terminal` under this session's read-only Git metadata policy; native shell follow-up was denied by the lean-ctx hook. Use ctx_shell for permitted checks; Git publication remains pending a session with writable Git metadata.
