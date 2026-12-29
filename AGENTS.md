# Repository Guidance

## Engineering standards
- Follow the existing Android architecture and Kotlin/Java conventions. Inspect source and Gradle configuration before proposing changes.
- Preserve the project's existing module boundaries and supported-device assumptions. Do not invent sensor availability or API support.
- Keep changes minimal and modular. Avoid unnecessary dependencies, background polling, persistent work, and redundant sampling.
- Prioritize accurate readings, clear capability reporting, low resource use, lifecycle correctness, and safe cleanup.
- Treat Shizuku as the approved privileged access path where required. Do not assume root access or silently replace the privilege model.
- Distinguish API capability from successful runtime verification on a real device.

## Android and thermal-monitoring review
- Check sensor discovery, units, conversion, unavailable readings, stale data, sampling cadence, and device/API differences.
- Review Shizuku connection lifecycle, UID 2000 assumptions, permission/authorization checks, service death/reconnection, command input, and cleanup.
- Ensure monitoring stops when disabled or no longer needed. Avoid excessive polling, wakeups, or work while backgrounded.
- Check UI state and error reporting so unsupported, inaccessible, stale, and valid readings are not conflated.

## Code Review Rules
- Report only actionable defects, regressions, security risks, or meaningful performance/reliability problems introduced by the change.
- Include severity, exact file/line, concrete failure scenario, and minimal fix when clear.
- Do not report speculative or pre-existing issues as new findings.
- Check relevant tests and CI evidence; never claim build or device tests passed without evidence.
- A clean review is not proof of correctness. Failed, skipped, incomplete, or unavailable checks are not approval.
- Review only. Do not modify code, approve, or merge a PR.
- Apply the additional security-specific review requirements in [SECURITY.md](SECURITY.md).

## Branch and scope discipline
- Inspect actual PR base/head and current source. Do not assume branch names or modify unrelated branches.
