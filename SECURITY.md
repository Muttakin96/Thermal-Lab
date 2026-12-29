# Security Review Guidelines

## Review priorities
- Review Shizuku/Binder access, authorization, UID assumptions, command construction, input validation, service state, and privileged-operation exposure.
- Do not assume root or treat Shizuku availability as proof that an operation is authorized.
- Check shell/process invocation for injection, unsafe argument construction, unbounded output, and sensitive command logging.
- Review thermal/sensor data access for unintended cross-app exposure, unsafe file paths, and incorrect permission assumptions.
- Check exported components, intents, notification actions, and background services for unintended access or persistence.
- Review stored preferences, logs, backups, and diagnostics for sensitive data exposure.
- Check dependency and build changes for untrusted repositories, suspicious scripts, credential exposure, and supply-chain risks.

## Finding requirements
- Report only concrete, plausible vulnerabilities introduced or materially worsened by the change.
- State affected asset or privilege, attacker capability, preconditions, impact, and exact file/line.
- Distinguish exploitable vulnerabilities from defense-in-depth suggestions; do not inflate severity.
- Do not expose credentials or sensitive device data in review comments.
- Request missing context where the diff is insufficient. Never mark an incomplete security review clean.
