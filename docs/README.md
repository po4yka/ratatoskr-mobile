# Mobile documentation

- `ARCHITECTURE.md` — KMP/native ownership, share flows, queue, auth, cache, and releases.
- `REQUIREMENTS.md` — product, offline, lifecycle, accessibility, and privacy requirements.
- `DOMAIN.md` — capture drafts, staged files, queue, device connection, and operations.
- `INTERFACES.md` — Android/iOS share, Platform, deep-link, background, and notification boundaries.
- `DATA_MODEL.md` — local shared/native state and retention.
- `THREAT_MODEL.md` — hostile input, local credential/file, deep-link, and lifecycle risks.
- `TESTING.md` — KMP, Android, iOS, lifecycle, security, and E2E tests.
- `ENGINEERING_RULES.md` — detailed subsystem rules that `AGENTS.md` points to.
- `ACCESSIBILITY_PRIVACY_CHECKLIST.md` — accessibility and privacy evidence, and what a release still
  needs.
- `IMPLEMENTATION_PLAN.md` — ordered mobile vertical slices.
- `adr/README.md` — decision process.
- `specs/` — how each part behaves today, one file per topic.

Accepted architecture decisions cover the shared KMP boundary, the Android Share Target lifecycle, the
iOS Share Extension handoff, the durable Room queue, native secure device authentication, and
resumable file transfer with local erasure.

Root: `README.md`, `AGENTS.md`, `DEVELOPMENT.md`, `SECURITY.md`.
